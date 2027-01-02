package io.github.russianranger.exile4android;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.text.*;
import java.util.*;

public final class Home extends Activity {
    static final int BG=0xff0d1218,CARD=0xff15202a,DIM=0xffafbec9,WHITE=0xfff4efe4,
            GOLD=0xffefc17d,SEA=0xff84d9c3,EDGE=0xff2b3944,ERR=0xfffca189;
    static final String[] TABS={"Play","Setup","Backups","Diagnostics"};
    private static final int PICK_FILE=80,PICK_FOLDER=81,PICK_PLACE=82;
    int tab,epoch=-1,focus=-1;
    /** Android's settings are open for the permission that the folder picker needs next. */
    boolean asking;
    /** The test that is open, 1 or 2, when it began, and how far the first one came. See {@link #tested}. */
    private int testing,reach;
    private long asked;
    boolean compact;
    String pending="";
    SharedPreferences prefs;
    Windows windows;
    LinearLayout page,nav;
    TextView status;
    /** Power and heat during a session, on the Play page only. */
    TextView live;
    /** This window leaves the sticks and buttons to the game. */
    boolean quiet;
    ScrollView scroll;
    final Handler main=new Handler(Looper.getMainLooper());
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    LinearLayout layout(boolean row){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    void pad(View v,int h,int t){v.setPadding(dp(h),dp(t),dp(h),dp(t));}
    GradientDrawable box(int fill,int line,int radius){
        GradientDrawable b=new GradientDrawable();b.setCornerRadius(dp(radius));b.setColor(fill);
        if(line!=0)b.setStroke(Math.max(1,dp(1)),line);return b;
    }
    void gap(LinearLayout l,int n){l.addView(new Space(this),l.getOrientation()==LinearLayout.VERTICAL?1:dp(n),l.getOrientation()==LinearLayout.VERTICAL?dp(n):1);}
    TextView text(LinearLayout l,String s,float size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setIncludeFontPadding(false);t.setLineSpacing(dp(1),1);l.addView(t);return t;
    }
    void flex(LinearLayout into,View v){into.addView(v,new LinearLayout.LayoutParams(into.getOrientation()==LinearLayout.HORIZONTAL?0:-1,into.getOrientation()==LinearLayout.HORIZONTAL?-2:0,1));}
    TextView button(LinearLayout l,String s,boolean accent,Runnable click){
        TextView b=text(l,s,compact?12:13,accent?BG:WHITE,true);pad(b,14,9);
        b.setMinHeight(dp(42));b.setGravity(Gravity.CENTER);b.setFocusable(true);b.setClickable(true);
        b.setOnClickListener(v->click.run());
        View.OnFocusChangeListener style=(view,focused)->{
            b.setBackground(box(focused?0xffffd79b:accent?GOLD:0xff1e2e39,focused?WHITE:accent?0:0xff3a4e5c,8));
            b.setTextColor(focused||accent?BG:WHITE);
        };
        style.onFocusChange(b,false);b.setOnFocusChangeListener(style);
        return b;
    }
    TextView job(LinearLayout l,String name,boolean primary,Runnable run){
        TextView v=button(l,name,primary,run);
        if(Session.busy.get()){v.setEnabled(false);v.setAlpha(.48f);}
        return v;
    }
    LinearLayout card(String title,String summary){
        LinearLayout c=layout(false);c.setBackground(box(CARD,EDGE,12));pad(c,16,13);
        text(c,title,16,WHITE,true);gap(c,5);text(c,summary,13,DIM,false);gap(c,12);page.addView(c,-1,-2);gap(page,10);return c;
    }
    LinearLayout row(LinearLayout parent){LinearLayout r=layout(true);parent.addView(r,-1,-2);return r;}
    private void navigate(int n){tab=n;focus=n;render(false);}
    void start(String op,Uri uri){
        if(Session.busy.get())return;
        if(Build.VERSION.SDK_INT>=33&&!prefs.getBoolean("asked",false)&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            prefs.edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},50);
        }
        Session.request(this,op,uri);
    }
    void confirm(String title,String detail,Runnable run){confirm(title,detail,"Continue",run);}
    void confirm(String title,String detail,String yes,Runnable run){
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(detail).setNegativeButton("Cancel",null).setPositiveButton(yes,(dialog,i)->run.run()));
    }
    AlertDialog show(AlertDialog.Builder dialog){
        // A dialog takes the sticks and buttons for itself, also on the lower screen.
        return dialog.setOnDismissListener(gone->{if(panel())front();}).show();
    }
    void pick(String op,String name){pick(op,name,null);}
    /** @param where the picker should begin, or null for its own choice */
    void pick(String op,String name,Uri where){
        pending=op;
        Intent intent=new Intent(name==null?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE).setType(name==null?"*/*":"application/zip");
        if(name!=null)intent.putExtra(Intent.EXTRA_TITLE,name);
        if(where!=null)intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,where);
        try{startActivityForResult(intent,PICK_FILE);}
        catch(ActivityNotFoundException missing){say("Open Android Files to select documents");}
    }
    void say(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    @Override protected void onActivityResult(int request,int code,Intent data){
        super.onActivityResult(request,code,data);
        if(request==PICK_FOLDER&&code==RESULT_OK&&data!=null&&data.getData()!=null)start("client-check",data.getData());
        if(request==PICK_PLACE&&code==RESULT_OK&&data!=null&&data.getData()!=null)
            try{place(FolderAccess.path(this,data.getData()));}catch(Stop reason){say(reason.getMessage());}
        if(request==PICK_FILE&&code==RESULT_OK&&data!=null&&data.getData()!=null&&!pending.isEmpty()){
            String op=pending;pending="";Uri uri=data.getData();
            if(op.equals("import"))confirm("Import a test snapshot?","Both databases will be checked before the profile changes. The previous generation stays available.",()->start(op,uri));
            else if(op.equals("saves-import"))confirm("Go back to the characters in this file?","They take the place of the present ones. The file is checked first, and the present state is copied into the game folder.",()->start(op,uri));
            else start(op,uri);
        }
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);prefs=Session.prefs(this);windows=RuntimePack.windows(this);
        if(state!=null){tab=state.getInt("tab");pending=state.getString("pending","");asking=state.getBoolean("asking");testing=state.getInt("testing");reach=state.getInt("reach");}
        if(!Session.busy.get()&&prefs.getBoolean("interrupted",false)){
            String op=prefs.getString("lastOp","");
            // Whatever it was, the next start of the servers must not find the databases of two different states.
            boolean played=op.equals("play"),switching=SaveCopies.pending(new File(RuntimePack.profile(this),"data"));
            prefs.edit().putString("last",played?"The last session was cut off. The server saves every 15 seconds, so little can be missing."
                :op.startsWith("client")||op.equals("undo")?"Work on the game folder was interrupted. Do it again."
                :op.equals("zip-unpack")?"Unpacking was interrupted. It can go on where it was, under Setup.":op.startsWith("zip")?"This was interrupted. Do it again."
                :op.equals("saves-restore")||op.equals("saves-import")?"Going back to a copy was interrupted. Your characters are those from before or those of the copy, and nothing is lost. Do it again."
                :op.startsWith("saves")?"This was interrupted. Your characters are as they were. Do it again.":"Previous task interrupted. Check the active profile.")
                .putBoolean("ok",false).putBoolean("interrupted",false).putBoolean("cut",played).apply();
            // Its progress has no copy in the game folder yet, and an uninstall would take it along.
            if(played||switching)Session.request(this,"saves-copy",null);
        }
        if(!Session.busy.get()&&new File(getNoBackupFilesDir(),"test-profile/current").isFile())Session.request(this,"refresh",null);
        render(false);
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);b.putString("pending",pending);b.putBoolean("asking",asking);b.putInt("testing",testing);b.putInt("reach",reach);}
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(epoch!=Session.change)render(true);
            if(Session.busy.get())status.setText(Session.progress);
            if(live!=null&&Session.ready)live.setText(vitals());
            if(below()&&panel()!=quiet)render(true);
            if(Session.launch&&Session.ready){Session.launch=false;openGame();}
            if(testing>0)tested();
            main.postDelayed(this,Session.ready?1000:200);
        }
    };
    /** Whether this app is on the Thor's lower screen, and the game can stay in front on the upper one. */
    boolean below(){return getDisplay()!=null&&getDisplay().getDisplayId()!=Display.DEFAULT_DISPLAY;}
    /** The other screen of this device, or null. */
    Display other(){
        for(Display display:getSystemService(android.hardware.display.DisplayManager.class).getDisplays())
            if(display.getDisplayId()!=Display.DEFAULT_DISPLAY&&display.getState()!=Display.STATE_OFF)return display;
        return null;
    }
    /** The game runs and this app lies below it. */
    boolean panel(){return below()&&Session.ready&&GameState.read(windows.box).runs();}
    /** Brings the open game to the front of the upper screen. */
    void front(){if(Session.choice!=null)show(Session.choice,false);}
    private void show(Windows.Choice choice,boolean again){
        // The game belongs on the main screen, also when this app was moved to the Thor's lower one.
        startActivity(GameScreen.play(this,Session.client(this),choice,again,prefs.getBoolean("numbers",true)),ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle());
    }
    /** The game closes first. Then the servers save. */
    void stopSession(){Session.stop(this);}
    /** While the game runs, this app is a panel there: it shows power and heat, and stops the game without freezing it. */
    void moveBelow(){
        Display other=other();
        if(other!=null)try{
            startActivity(new Intent(this,Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),ActivityOptions.makeBasic().setLaunchDisplayId(other.getDisplayId()).toBundle());
        }catch(SecurityException|IllegalArgumentException refused){say("This device does not let the app move there. Its own menu may.");}
    }
    @Override protected void onResume(){
        super.onResume();
        windows=RuntimePack.windows(this);
        if(asking){
            asking=false;
            if(!FolderAccess.granted())say("Without access to all files the app cannot use your game folder.");
            else if(pending.equals("zip-look"))pickZip();else pickFolder();
        }
        // Whatever comes to a screen last also gets the sticks and buttons. Those belong to the game.
        if(panel())front();
        render(true);main.post(tick);
    }
    @Override protected void onPause(){main.removeCallbacks(tick);super.onPause();}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(e.getAction()==KeyEvent.ACTION_DOWN){
            if(e.getKeyCode()==KeyEvent.KEYCODE_BUTTON_L1){navigate((tab+3)%4);return true;}
            if(e.getKeyCode()==KeyEvent.KEYCODE_BUTTON_R1){navigate((tab+1)%4);return true;}
            if(e.getKeyCode()==KeyEvent.KEYCODE_BUTTON_B&&tab>0){navigate(0);return true;}
        }
        return super.dispatchKeyEvent(e);
    }
    void render(boolean retain){
        int y=retain&&scroll!=null?scroll.getScrollY():0;
        live=null;epoch=Session.change;
        // Keep the picture on during a test. Installs only need the processor, and the service sees to that.
        if(Session.busy.get()&&(Session.action.startsWith("probe")||Session.playing()&&!Session.ready))getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // A touch down there must not take the sticks and buttons away from the game.
        quiet=panel();
        if(quiet)getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        compact=getResources().getConfiguration().screenWidthDp<760||getResources().getConfiguration().screenHeightDp<395;
        LinearLayout base=layout(true);base.setBackgroundColor(BG);
        base.setOnApplyWindowInsetsListener((v,w)->{
            Insets in=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(in.left,in.top,in.right,in.bottom);return w;
        });
        nav=layout(false);nav.setBackgroundColor(0xff111a22);pad(nav,compact?9:14,compact?10:18);
        base.addView(nav,dp(compact?132:169),-1);
        LinearLayout brand=row(nav);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.mark);brand.addView(logo,dp(37),dp(37));gap(brand,5);
        TextView name=text(brand,"EXILE",compact?16:20,GOLD,true);name.setLetterSpacing(.15f);
        gap(nav,compact?10:23);
        for(int i=0;i<4;i++){
            int n=i;
            TextView item=text(nav,TABS[i],compact?13:14,n==tab?GOLD:DIM,true);
            item.setGravity(Gravity.CENTER_VERTICAL);item.setMinHeight(dp(compact?40:47));pad(item,13,7);
            item.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            item.setFocusable(true);item.setOnClickListener(v->navigate(n));
            View.OnFocusChangeListener select=(v,f)->{
                item.setBackground(box(n==tab?0xff322b23:f?0xff243340:0,f?GOLD:n==tab?0xff574532:0,8));
                item.setTextColor(f?WHITE:n==tab?GOLD:DIM);
            };
            item.setOnFocusChangeListener(select);select.onFocusChange(item,false);gap(nav,4);
        }
        flex(nav,new Space(this));
        TextView version=text(nav,"Version  "+BuildConfig.VERSION_NAME,11,DIM,false);pad(version,4,2);
        LinearLayout body=layout(false);pad(body,compact?14:25,compact?9:17);
        base.addView(body,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout top=row(body);
        TextView h=text(top,TABS[tab],compact?21:25,WHITE,true);h.setTypeface(Typeface.SERIF);
        flex(top,new Space(this));TextView badge=text(top,"LOCAL  /  PREVIEW",10,SEA,true);
        badge.setLetterSpacing(.09f);gap(body,compact?8:13);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(true);
        page=layout(false);scroll.addView(page,-1,-2);flex(body,scroll);
        switch(tab){
            case 1:setup();break;
            case 2:backups();break;
            case 3:diagnostics();break;
            default:play();
        }
        gap(body,6);LinearLayout bottom=row(body);
        boolean busy=Session.busy.get();
        status=new TextView(this);status.setMaxLines(2);status.setTextSize(12);
        status.setTextColor(busy?GOLD:prefs.getBoolean("ok",true)?SEA:ERR);
        status.setText(busy?Session.progress:prefs.getString("last","Ready for setup"));flex(bottom,status);
        // The Play page has its own button for this.
        if(busy&&Session.cancellable()&&!(tab==0&&Session.ready))button(bottom,Session.ready?"Save and stop":"Cancel",false,this::stopSession);
        setContentView(base);
        if(focus>=0&&nav.getChildCount()>2+focus*2){nav.getChildAt(2+focus*2).requestFocus();focus=-1;}
        if(y>0)scroll.post(()->scroll.scrollTo(0,y));
    }
    String readiness(RuntimePack r){
        if(!r.installed(this))return r.outdated(this)?"New version to download":"Setup required";
        return r.hash.equals(prefs.getString(r.id+"Passed",""))?"Test passed":"Ready to test";
    }
    /** The first thing that is missing before the game can start, or null. */
    String missing(){
        File client=Session.client(this);
        if(!RuntimePack.SERVER.installed(this))return RuntimePack.SERVER.outdated(this)?"Step 1 of 3: this version of the app has newer servers. Download them.":"Step 1 of 3: install the local server.";
        if(client==null)return prefs.contains("zip")?"Step 2 of 3: unpack your game from its ZIP file.":"Step 2 of 3: choose the folder with your Windows game, or its ZIP file.";
        if(FolderAccess.granted()&&!client.isDirectory())return "Your game folder is not there. Insert its memory card.";
        if(!Session.prepared(this))return "Step 2 of 3: prepare your game folder"+(ClientFolder.changed(client)?" again.":".");
        if(!RuntimePack.WINDOWS.installed(this))return RuntimePack.WINDOWS.outdated(this)?"Step 3 of 3: this version of the app has a newer Windows runtime. Download it.":"Step 3 of 3: install the Windows runtime. The game runs in it.";
        return null;
    }
    void play(){
        String missing=missing();
        boolean playing=Session.playing(),up=playing&&Session.ready;
        FrameLayout hero=new FrameLayout(this);
        hero.setBackground(box(CARD,0,14));hero.setClipToOutline(true);
        hero.addView(new Vista(this),-1,dp(compact?209:240));
        LinearLayout content=layout(false);pad(content,compact?15:21,compact?14:22);
        TextView eyebrow=text(content,"THOR   /   LOCALEXILE",10,GOLD,true);eyebrow.setLetterSpacing(.12f);
        gap(content,7);text(content,"Path of Exile",compact?22:30,WHITE,false).setTypeface(Typeface.SERIF);
        gap(content,5);text(content,up?"The servers run on this device.\nThey save and stop when you close the game.":playing?"The game opens when its servers are up."
            :missing!=null?missing:prefs.getString("version","")+"\nAccount: "+prefs.getString("account","your LocalExile account"),compact?12:14,DIM,false);
        if(up){gap(content,6);live=text(content,vitals(),compact?12:14,SEA,true);}
        gap(content,compact?11:17);LinearLayout buttons=row(content);
        if(up){
            button(buttons,"Open the game",true,this::openGame);gap(buttons,8);
            button(buttons,"Save and stop",false,this::stopSession);
        }else if(missing!=null)button(buttons,"Open setup",true,()->navigate(1));
        else{
            job(buttons,"Play",true,()->{Session.launch=true;start("play",null);});
            // Only the test finds out which graphics driver works here.
            if(Check.read(windows.box,null)==null){gap(buttons,8);job(buttons,"Test first",false,this::testGame);}
        }
        if(missing==null&&!below()&&other()!=null){gap(buttons,8);button(buttons,"Lower screen",false,this::moveBelow);}
        hero.addView(content,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));page.addView(hero,-1,-2);
        gap(page,10);
        if(missing!=null)return;
        card("First login","The game asks for an email. Tap that field, press Back for the menu and choose Keyboard. Type your account name, tap the password field, type the password, then tap Log In. Enter does nothing. With Save Login Details ticked you do this only once.");
        String settings=prefs.getString("settings",Windows.DIRECTX);
        boolean keep=settings.equals(Windows.KEEP),again=!keep&&prefs.getBoolean("again",false),applied=!keep&&!again&&windows.applied(settings);
        int limit=limit();
        String own=windows.own().getOrDefault("limit","0");
        // The first settings take the limit from here. Later the game's own menu decides, and the lower limit counts.
        boolean lower=(keep||applied)&&!own.equals("0")&&(limit==0||Integer.parseInt(own)<limit);
        LinearLayout look=card("Game settings   ·   "+(keep?"left as they are":(settings.equals(Windows.VULKAN)?"Vulkan":"DirectX 11")+(applied?", in place":", with the next start")),
            keep?"The game keeps its own settings file. A new one starts with DirectX 12, which does not work here."
                :"Low details, 1280 × 720, "+(limit==0?"no frame limit":"at most "+limit+" FPS")+". The app puts this in place once. Later changes in the game's own menu stay. Try the other renderer if the picture stays black. Each has settings, keys and a saved login of its own.");
        if(lower){text(look,"The game's own limit is "+own+" FPS. Raise it in its menu, under Graphics.",13,GOLD,false);gap(look,12);}
        // These only matter for the next start of the game, so they work while the servers run.
        LinearLayout choice=row(look);
        button(choice,"Change",false,()->{
            prefs.edit().putString("settings",settings.equals(Windows.DIRECTX)?Windows.VULKAN:settings.equals(Windows.VULKAN)?Windows.KEEP:Windows.DIRECTX).remove("again").apply();render(true);
        });
        if(applied){
            gap(choice,8);button(choice,"Apply again",false,()->confirm("Start over with these settings?","The next start of the game replaces its settings, your key bindings and the saved login with the first ones.",
                "Start over",()->{prefs.edit().putBoolean("again",true).apply();render(true);}));
        }
        gap(choice,8);
        button(choice,limit==0?"No frame limit  ·  Change":"Limit "+limit+" FPS  ·  Change",false,()->{
            int next=limit==30?40:limit==40?60:limit==60?0:30;
            prefs.edit().putInt("limit",next).apply();render(true);
            say(next==0?"The app no longer limits the game. The limit in the game's own menu stays."
                :"From the next start the app holds the game at "+next+" FPS."+(next==30?"":" The game's own menu has a limit too, and the lower one counts."));
        });
        boolean numbers=prefs.getBoolean("numbers",true);
        gap(choice,8);button(choice,numbers?"Numbers shown  ·  Change":"Numbers hidden  ·  Change",false,()->{
            prefs.edit().putBoolean("numbers",!numbers).apply();render(true);
            say(numbers?"From the next start the game's picture stays free.":"From the next start the corner of the picture tells frame rate, power and heat.");
        });
        if(!playing)lastSession();
    }
    /** What the last session was like, and what to change for the next one. */
    void lastSession(){
        List<Map<String,String>> rows=SessionList.read(Session.client(this));
        if(rows.isEmpty())return;
        Map<String,String> last=rows.get(rows.size()-1);
        String advice=SessionList.advice(last),fps=last.getOrDefault("fps","");
        if(fps.isEmpty()&&advice.isEmpty())return;
        card("Last session"+(fps.isEmpty()?"":"   ·   "+FrameRate.text(fps,last.getOrDefault("fps_low","?"))),SessionList.line(last)+(advice.isEmpty()?"":"\n"+advice));
    }
    /** Frames per second at most, or 0. Nothing saves more power than a low one. */
    int limit(){return prefs.getInt("limit",30);}
    String vitals(){return Session.live.isEmpty()?"Measuring power and heat":Session.live;}
    /** What the player has chosen for the next start. */
    Windows.Choice choice(){
        return new Windows.Choice(prefs.getString("settings",Windows.DIRECTX),limit(),Session.cool(this)?Cores.game(Cores.groups()):"",prefs.getBoolean("quick",false),prefs.getString("driver",""));
    }
    /** What the game would find on this device and how fast it is, without the game, its servers or their heat. */
    void testGame(){
        confirm("Test the Windows runtime?","The screen of the game opens for less than a minute. You should see a golden bar that moves and hear a short tone. The left stick moves the bar, and any button changes its color. After twelve seconds the bar goes on in steps while the test measures how fast this device is. Then this page comes back with the result. Back opens a menu that can end it.\n\nThe game does not run, so the device hardly warms up.","Start",()->test(choice(),1));
    }
    /** @param turn 1, or 2 for the device's own driver after Turnip has failed */
    private void test(Windows.Choice choice,int turn){
        File client=Session.client(this);
        try{if(turn==1)windows.clear();else windows.aside();}catch(IOException kept){/* The new ones take their place. */}
        testing=turn;asked=SystemClock.elapsedRealtime();
        startActivity(GameScreen.test(this,client!=null&&FolderAccess.granted()&&client.isDirectory()?client:windows.box,choice,Cores.others(Cores.groups(),Session.cool(this))),
            ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle());
    }
    /** Looks whether the test is over. If Turnip has failed, the device's own driver gets its turn, and the better one stays. */
    private void tested(){
        // Its screen has a process of its own, which ends with it. The next one needs a new one.
        List<ActivityManager.RunningAppProcessInfo> all=getSystemService(ActivityManager.class).getRunningAppProcesses();
        if(all!=null)for(ActivityManager.RunningAppProcessInfo process:all)if(process.processName.endsWith(":game"))return;
        Check check=Check.read(windows.box,Session.client(this));
        if(check==null){if(SystemClock.elapsedRealtime()-asked>20000)testing=0;return;}
        int turn=testing;
        testing=0;
        // Ended by hand, it says nothing about the driver.
        if(check.over())if(turn==1){
            prefs.edit().remove("trouble").apply();
            if(check.turnip()&&!check.draws()){
                reach=check.reach();
                prefs.edit().putString("trouble",check.text()).apply();
                say("The graphics driver of this app does not work here. Now the test tries the one of the device.");
                test(choice().with(Windows.OWN),2);
                return;
            }
        }else if(check.reach()>reach)prefs.edit().putString("driver",Windows.OWN).apply();
        render(true);
    }
    void openGame(){
        // The button stays for a moment after the servers have begun to stop.
        if(!Session.ready||Session.client(this)==null)return;
        // A test is still open. It needs the same screen, and it ends by itself.
        if(testing>0){main.postDelayed(this::openGame,1000);return;}
        // An open game only comes to the front, with what it was started with.
        if(Session.choice!=null&&GameState.read(windows.box).runs()){front();return;}
        Session.choice=choice();
        show(Session.choice,prefs.getBoolean("again",false));
        prefs.edit().remove("again").apply();
    }
    void pickZip(){pick("zip-look",null,FolderAccess.card(this));}
    void pickFolder(){pickFolder(PICK_FOLDER);}
    void pickFolder(int request){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:"+Environment.DIRECTORY_DOWNLOADS));
        try{startActivityForResult(intent,request);}
        catch(ActivityNotFoundException missing){say("This device has no folder picker.");}
    }
    /** Explains the permission before Android asks for it. */
    void chooseFolder(){
        if(FolderAccess.granted())pickFolder();
        else allow("Use your own game folder","The game stays where it is, for example on a memory card. Nothing is copied into the app.\n\n"
            +"Android first asks you to allow access to all files, because the game program needs real file paths. The app uses it only for the folder you choose. Looking at the folder changes nothing in it.","");
    }
    void chooseZip(){
        if(FolderAccess.granted())pickZip();
        else allow("Unpack a game from a ZIP file","The app unpacks it into a folder of its own, and leaves the ZIP as it is.\n\n"
            +"Android first asks you to allow access to all files, because the game program needs real file paths. The app uses it only for the ZIP you choose and the folder it makes.","zip-look");
    }
    /** @param next what the player wanted to pick */
    private void allow(String title,String detail,String next){
        confirm(title,detail,"Continue",()->{
            asking=true;pending=next;
            try{startActivity(FolderAccess.settings(this,false));}
            catch(ActivityNotFoundException none){
                try{startActivity(FolderAccess.settings(this,true));}
                catch(ActivityNotFoundException nothing){asking=false;say("This device has no setting for access to all files.");}
            }
        });
    }
    EditText field(LinearLayout row,String hint,String value,boolean secret){
        EditText edit=new EditText(this);edit.setHint(hint);edit.setText(value);edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        edit.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);   // Else the keyboard covers the whole screen.
        flex(row,edit);return edit;
    }
    /** Says exactly what setup changes in the player's folder before it changes anything. */
    void prepareFolder(){
        File client=Session.client(this);
        boolean steam=!new File(client,"Content.ggpk").isFile(),again=Session.prepared(this);
        File[] copies=new SaveCopies(client).list();
        String account=prefs.getString("account","");
        boolean exist=SaveCopies.exist(new File(RuntimePack.profile(this),"data")),known=exist&&!account.isEmpty(),back=!exist&&copies.length>0;
        LinearLayout form=layout(false);pad(form,22,8);
        TextView about=text(form,(again?"Everything is in place already. Doing it again repairs what is missing.\n\n":"")
            +"LocalExile works in this folder itself. It changes three things there:\n"
            +"•  adds Game.exe and Game.patched.exe, "+String.format(Locale.US,"%.0f MB",2*ClientFolder.program(client)/1e6)+"\n"
            +"•  points the login list "+(steam?"gateway_list.txt":"inside Content.ggpk")+" at this device, a few KB. The original is kept\n"
            +"•  adds a folder LocalExile with that list, copies of your characters and the data read from the game, about 120 MB\n\n"
            +(ClientFolder.occupied(client)?"Files with these names are here already, maybe from LocalExile on a PC. They go to the folder LocalExile/kept, and Undo puts them back.\n\n":"")
            +"Undo takes all of it out again, except the copies of your characters and the table of your sessions. Close the game first. Afterwards never start "+(steam?"PathOfExileSteam.exe":"PathOfExile.exe")+" from here: it would update the game past the version that the server runs."
            +(again?"":"\n\nThe first time also reads the game data. That can take many minutes"+(Session.cool(this)?", in cool mode even longer":"")+", and the screen may go dark."),13,DIM,false);
        about.setTextColor(0xffd8dfe4);
        EditText name=null,password=null;
        if(back)text(form,"\nYour characters come back from the copy of "+when(copies[0])+".",13,SEA,true);
        else if(known){
            text(form,"\nAccount: "+account+". Only if you want another password, type a new one.",13,SEA,true);
            password=field(row(form),"New password","",true);
        }else{
            text(form,"\nAccount for the game's login screen. It exists only on this device. Use a password of 4 or more characters that you use nowhere else.",13,SEA,true);
            LinearLayout login=row(form);
            name=field(login,"Name","exile",false);gap(login,12);password=field(login,"Password","",true);
        }
        ScrollView all=new ScrollView(this);all.addView(form);
        EditText who=name,secret=password;
        AlertDialog dialog=show(new AlertDialog.Builder(this).setTitle("Prepare this game folder?").setView(all).setNegativeButton("Cancel",null).setPositiveButton("Prepare",null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(secret!=null){
                String n=who==null?null:who.getText().toString().trim(),p=secret.getText().toString();
                // The focus also scrolls to the field.
                if(n!=null&&!n.matches("[A-Za-z0-9_-]{3,32}")){who.setError("3 to 32 letters, digits, _ or -");who.requestFocus();return;}
                if(!p.matches(n==null?"|[!-~]{4,64}":"[!-~]{4,64}")){secret.setError("4 to 64 letters, digits or signs, no spaces");secret.requestFocus();return;}
                Session.login=new String[]{n,p};
            }
            dialog.dismiss();start("client-setup",null);
        });
    }
    static String when(File copy){
        try{return DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(SaveCopies.date(copy));}
        catch(ParseException e){return copy.getName();}
    }
    void folderCard(){
        if(prefs.contains("zip")){zipCard();return;}
        File client=Session.client(this);
        String version=prefs.getString("version","");
        boolean ready=Session.prepared(this);
        LinearLayout c=card("2   Game folder   ·   "+(client==null?"Not chosen":ready?"Ready":version.isEmpty()?"Not checked yet":"Not prepared"),
            client==null?"Choose the folder that holds PathOfExile.exe. The game stays there, on internal storage or on a memory card. Version 3.29.3c or 3.29.3d. If the game is still in a ZIP file, the app can unpack it."
                :FolderAccess.label(this,client)+(version.isEmpty()?"":"\nPath of Exile "+version));
        LinearLayout buttons=row(c);
        boolean server=RuntimePack.SERVER.installed(this);
        if(client!=null&&server){
            if(version.isEmpty())job(buttons,"Check version",true,()->start("client-check",null));
            else job(buttons,ready?"Prepare again":"Prepare",!ready,this::prepareFolder);
            gap(buttons,8);
        }
        job(buttons,client==null?"Choose folder":"Change folder",client==null&&server,this::chooseFolder);
        gap(buttons,8);job(buttons,"Unpack a ZIP",false,this::chooseZip);
        if(client==null||!ClientFolder.changed(client))return;
        gap(buttons,8);job(buttons,"Undo",false,()->confirm("Take the changes out again?",
            "Close the game first. The original login list goes back into it. The copies of the game program and of the game data and the start files are deleted, as far as they are from this app. Your characters stay, and so does the folder LocalExile with their copies and the table of your sessions. You can prepare the game again at any time.",
            "Undo",()->start("undo",null)));
    }
    /** The game is still in a ZIP file, or only a part of it is unpacked. */
    void zipCard(){
        File zip=new File(prefs.getString("zip","")),place=new File(prefs.getString("place","")),parent=place.getParentFile();
        boolean begun=Unpacking.begun(place),there=!FolderAccess.granted()||zip.isFile();
        long size=prefs.getLong("zipSize",0);
        String where=FolderAccess.label(this,place);
        LinearLayout c=card("2   Game folder   ·   "+(begun?"Unpacked to "+prefs.getInt("zipDone",0)+" %":"Still in a ZIP"),(there?FolderAccess.label(this,zip):zip.getName()+" is not there. Insert its memory card.")+"\n"
            +(begun?"It goes to "+where+". Nothing is lost by a break or a restart. It goes on where it was."
                :"Unpacked it has "+Unpacking.gigabytes(size)+" and goes to "+where+", where "+Unpacking.gigabytes(parent==null?0:parent.getUsableSpace())+" are free. The ZIP stays as it is."));
        LinearLayout buttons=row(c);
        job(buttons,begun?"Go on":"Unpack",there,()->{
            if(begun)start("zip-unpack",null);
            else confirm("Unpack the game?","It goes to "+where+". How long that takes depends on the memory card, from ten minutes to an hour. The screen may go dark, and you can use other apps meanwhile.\n\n"
                +"You can cancel at any time and go on later."+(prefs.getBoolean("guard",true)?" If the device gets too warm, the app waits until it has cooled down.":""),"Unpack",()->start("zip-unpack",null));
        });
        gap(buttons,8);
        if(begun){
            job(buttons,"Delete what is there",false,()->confirm("Delete what was unpacked?","The unfinished folder "+Unpacking.unfinished(place).getName()+" goes away. The ZIP stays.","Delete",()->start("zip-drop",null)));
            return;
        }
        job(buttons,"Other place",false,()->{
            List<File> all=FolderAccess.places(this);
            String[] names=new String[all.size()+1];
            for(int i=0;i<all.size();i++)names[i]=FolderAccess.label(this,all.get(i))+"   ·   "+Unpacking.gigabytes(all.get(i).getUsableSpace())+" free";
            names[all.size()]="Another folder";
            show(new AlertDialog.Builder(this).setTitle("Where should the game go?").setItems(names,(dialog,i)->{
                if(i<all.size())place(all.get(i));else pickFolder(PICK_PLACE);
            }).setNegativeButton("Cancel",null));
        });
        gap(buttons,8);job(buttons,"Other ZIP",false,this::chooseZip);
        gap(buttons,8);job(buttons,"Not now",false,()->{prefs.edit().remove("zip").remove("place").remove("zipSize").apply();render(true);});
    }
    /** The game gets a folder of its own there. */
    void place(File parent){prefs.edit().putString("place",Unpacking.free(parent).getPath()).apply();render(true);}
    void windowsCard(){
        RuntimePack r=RuntimePack.WINDOWS;
        boolean there=r.installed(this);
        Check last=there?Check.read(windows.box,Session.client(this)):null;
        LinearLayout c=card("3   Windows runtime   ·   "+(there?last==null?"Ready to test":last.good()?"Test passed":"Test failed":r.outdated(this)?"New version to download":"Setup required"),
            "It runs the Windows game inside this app: Wine, the translator for its program, and the graphics layer with its driver."+(there?" The test shows in less than a minute what this device can do, without the game.":""));
        if(last!=null){
            String trouble=prefs.getString("trouble","");
            text(c,(trouble.isEmpty()?"Last test: ":"Last test, with the device's own graphics driver: ")+last.text(),13,last.good()?SEA:ERR,false);gap(c,5);
            if(!trouble.isEmpty()){text(c,"Before that, with Turnip: "+trouble,13,DIM,false);gap(c,5);}
            if(!last.speed().isEmpty())text(c,"First estimate: "+last.speed(),13,DIM,false);
            gap(c,12);
        }
        LinearLayout buttons=row(c);
        if(there){job(buttons,"Test",last==null,this::testGame);gap(buttons,8);}
        get(buttons,r,"Windows runtime");
    }
    void heatCard(){
        boolean cool=Session.cool(this),guard=prefs.getBoolean("guard",true),quick=prefs.getBoolean("quick",false);
        LinearLayout c=card("Heat and power   ·   "+(cool?"Cool mode":"Full speed"),(cool
            ?"The servers stay on the small processor cores while those are fast enough, and the game stays off the fastest one. That saves power, and preparing takes longer. Try full speed if the game stutters."
            :"Every processor core may be used, which needs more power. Cool mode keeps the servers on the small cores and the game off the fastest one.")
            +"\n"+(guard?"Warning at "+Vitals.WARN+" °C battery or "+Vitals.SLOW+" °C processor temperature. At "+Vitals.STOP+" or "+Vitals.CRITICAL_CORE+" °C the app closes the game and saves."
                :"The heat guard is off. The game goes on however hot the device gets.")
            +"\n"+(quick?"Fast translation is on. If the game crashes or stands still, go back to the careful one."
                :"Fast translation of the Windows program saves a little, but the game may crash. The test of the Windows runtime shows how much."));
        LinearLayout buttons=row(c);
        job(buttons,cool?"Use full speed":"Use cool mode",!cool,()->{prefs.edit().putBoolean("cool",!cool).apply();render(true);});
        gap(buttons,8);job(buttons,guard?"Heat guard on  ·  Change":"Heat guard off  ·  Change",false,()->{prefs.edit().putBoolean("guard",!guard).apply();render(true);});
        gap(buttons,8);job(buttons,quick?"Fast translation  ·  Change":"Careful translation  ·  Change",false,()->{prefs.edit().putBoolean("quick",!quick).apply();render(true);});
    }
    /** The buttons that bring a package here. */
    private void get(LinearLayout buttons,RuntimePack r,String title){
        job(buttons,r.installed(this)?"Reinstall":"Download",!r.installed(this),()->
            confirm("Install "+title+"?",String.format(Locale.US,"Download %.0f MB from GitHub. Allow %.1f GB of free internal storage for staging. Your characters and settings stay.",r.bytes/1000000d,(r.bytes+r.expanded+(512L<<20))/1e9),()->start("install-"+r.id,null)));
        gap(buttons,8);job(buttons,r==RuntimePack.SERVER?"Import server ZIP":"Import runtime ZIP",false,()->pick("install-"+r.id,null));
    }
    void setup(){
        RuntimePack server=RuntimePack.SERVER;
        LinearLayout c=card("1   Local server   ·   "+readiness(server),"The game's servers, for this device only. The test starts them twice, measures them and checks that they save when stopped. It needs no game files.");
        LinearLayout buttons=row(c);
        if(server.installed(this)){job(buttons,"Run test",Session.client(this)==null,()->start("probe-server",null));gap(buttons,8);}
        get(buttons,server,"Local server");
        folderCard();
        windowsCard();
        text(page,"Options",14,GOLD,true);gap(page,8);
        heatCard();
        boolean fast=prefs.getBoolean("fast",true);
        LinearLayout mode=card("Speed of the servers","Fast mode uses far less CPU time. Every test checks it first and falls back by itself. Choose Compatibility only if a test still fails.");
        job(row(mode),fast?"Fast  ·  Change":"Compatibility  ·  Change",false,()->{prefs.edit().putBoolean("fast",!fast).apply();render(true);});
        boolean own=prefs.getString("driver","").equals(Windows.OWN);
        LinearLayout driver=card("Graphics driver","The Windows runtime brings Turnip, a driver for Adreno chips like the Thor's. If it fails in the test, the app goes over to the device's own. Change it by hand if the game shows wrong pictures or closes.");
        job(row(driver),own?"The device's own  ·  Change":"Turnip  ·  Change",false,()->{
            SharedPreferences.Editor note=prefs.edit().remove("trouble");
            (own?note.remove("driver"):note.putString("driver",Windows.OWN)).apply();render(true);
        });
    }
    void backups(){
        File client=Session.client(this);
        File[] copies=client==null?new File[0]:new SaveCopies(client).list();
        int damaged=client==null?0:new SaveCopies(client).damaged().length;
        LinearLayout real=card("Your characters",(copies.length==0?"After every session a copy of your account and characters goes into your game folder, under LocalExile. The last five stay."
            :"Newest copy: "+when(copies[0])+". "+copies.length+(copies.length==1?" copy is":" copies are")+" in your game folder, under LocalExile.")
            +" They outlive this app, but not the loss of that storage. So save one elsewhere from time to time."+(damaged==0?"":" "+damaged+(damaged==1?" damaged one is":" damaged ones are")+" kept apart."));
        LinearLayout choice=row(real);
        boolean exist=client!=null&&SaveCopies.exist(new File(RuntimePack.profile(this),"data"));
        if(exist){job(choice,"Copy now",false,()->start("saves-copy",null));gap(choice,8);}
        if(copies.length>0)job(choice,"Go back to a copy",false,()->{
            String[] names=new String[copies.length];
            for(int i=0;i<names.length;i++)names[i]=when(copies[i]);
            show(new AlertDialog.Builder(this).setTitle("Go back to which copy?").setItems(names,(dialog,i)->
                confirm("Go back to "+names[i]+"?","Your characters return to that moment. The copy is checked first, and the present state gets a copy too.",()->start("saves-restore",Uri.fromParts("copy",copies[i].getName(),null)))).setNegativeButton("Cancel",null));
        });
        if(client!=null){
            if(exist||copies.length>0)gap(real,8);
            LinearLayout away=row(real);
            if(exist||copies.length>0){
                job(away,"Save elsewhere",false,()->pick("saves-export","Exile4Android-characters-"+new SimpleDateFormat("yyyyMMdd-HHmm",Locale.US).format(new Date())+".zip",FolderAccess.elsewhere(this,client)));gap(away,8);
            }
            job(away,"Use a saved file",false,()->pick("saves-import",null,FolderAccess.elsewhere(this,client)));
        }
        text(page,"Recovery test",14,GOLD,true);gap(page,8);
        int n=prefs.getInt("step",-1);
        LinearLayout c=card(n<0?"Create a test profile":"Test checkpoint "+n,n<0?"This is a disposable two-database profile. It contains no real accounts or game data.":"Advance, save a snapshot and advance again. Restore to check that both databases move together.");
        LinearLayout b=row(c);
        job(b,n<0?"Create profile":"Advance",true,()->start("advance",null));
        if(n>=0){
            gap(b,7);job(b,"Snapshot",false,()->start("backup",null));
            if(prefs.getBoolean("rollback",false)){gap(b,7);job(b,"Roll back",false,()->confirm("Switch to previous state?","You can switch back until the next change.",()->start("rollback",null)));}
        }
        LinearLayout lower=card("Restore & transfer","Seven snapshots stay in private storage. Export the latest test ZIP to keep a copy after uninstall.");
        LinearLayout options=row(lower);
        if(prefs.getBoolean("snap",false)){
            job(options,"Restore",true,()->confirm("Restore latest snapshot?","The current test profile will be kept for rollback.",()->start("restore",null)));
            gap(options,8);job(options,"Export ZIP",false,()->pick("export","Exile4Android-test.zip"));gap(options,8);
        }
        job(options,"Import ZIP",false,()->pick("import",null));
    }
    void diagnostics(){
        LinearLayout card=card("Support report","Includes device details, test results, the raw logs of the last six runs, the game's own log and your /bug reports. The logs name folders, your account and your characters. Read them before you post them publicly. Saved databases stay out.");
        job(row(card),"Export diagnostics",true,()->pick("report","Exile4Android-diagnostics-"+System.currentTimeMillis()+".zip"));
        sessions();
        text(page,"Local server",14,GOLD,true);gap(page,5);text(page,prefs.getString("serverResult",prefs.getString("serverStage","Not tested yet.")),12,DIM,false);
        gap(page,12);text(page,"Recent tasks",14,GOLD,true);gap(page,6);
        text(page,prefs.getString("history","Run a test or create a backup to see timings."),12,DIM,false).setTypeface(Typeface.MONOSPACE);
        gap(page,12);button(row(page),"Licenses",false,this::licenses);
    }
    private void licenses(){
        String all;
        try{all=new String(Windows.read(getAssets()::open,"licenses.txt"),java.nio.charset.StandardCharsets.UTF_8);}catch(IOException broken){return;}
        LinearLayout form=layout(false);pad(form,22,8);text(form,all,12,0xffd8dfe4,false);
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        show(new AlertDialog.Builder(this).setTitle("Licenses").setView(scroll).setPositiveButton("Close",null));
    }
    /** The latest game sessions, and what the player has noted about them. */
    void sessions(){
        File client=Session.client(this);
        List<Map<String,String>> rows=client==null?new ArrayList<>():SessionList.read(client);
        if(rows.isEmpty()&&!prefs.contains("sessionResult"))return;
        StringBuilder text=new StringBuilder();
        for(int i=rows.size()-1;i>=Math.max(0,rows.size()-4);i--)text.append(text.length()==0?"":"\n").append(SessionList.line(rows.get(i)));
        LinearLayout c=card("Game sessions",text.length()==0?prefs.getString("sessionResult",""):text.toString());
        if(text.length()>0&&prefs.contains("sessionResult")){text(c,"The last one in detail: "+prefs.getString("sessionResult",""),12,DIM,false);gap(c,12);}
        String advice=rows.isEmpty()?"":SessionList.advice(rows.get(rows.size()-1));
        if(!advice.isEmpty()){text(c,advice,13,GOLD,false);gap(c,12);}
        if(!rows.isEmpty())button(row(c),"Note about the last one",false,()->{
            LinearLayout form=layout(false);pad(form,22,8);
            text(form,"What did you see? The table LocalExile/"+SessionList.NAME+" in your game folder keeps it, so that you can compare settings.",13,0xffd8dfe4,false);
            EditText note=field(row(form),"For example: 30 FPS in town, 22 in fights",rows.get(rows.size()-1).getOrDefault("note",""),false);
            show(new AlertDialog.Builder(this).setTitle("Note about "+rows.get(rows.size()-1).get("date")).setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,i)->{
                try{SessionList.note(client,note.getText().toString());}
                catch(IOException e){say("The game folder cannot be changed. Check its memory card.");}
                render(true);
            }));
        });
    }
}
