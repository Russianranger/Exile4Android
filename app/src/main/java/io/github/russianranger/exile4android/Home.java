package io.github.russianranger.exile4android;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.Locale;

public final class Home extends Activity {
    static final int BG=0xff0d1218,CARD=0xff15202a,DIM=0xffafbec9,WHITE=0xfff4efe4,
            GOLD=0xffefc17d,SEA=0xff84d9c3,EDGE=0xff2b3944,ERR=0xfffca189;
    static final String[] TABS={"Play","Setup","Backups","Diagnostics"};
    int tab,epoch=-1,focus=-1;
    boolean compact;
    String pending="";
    SharedPreferences prefs;
    FramePanel panel;
    LinearLayout page,nav;
    TextView status;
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
    void confirm(String title,String detail,Runnable run){
        new AlertDialog.Builder(this).setTitle(title).setMessage(detail).setNegativeButton("Cancel",null)
            .setPositiveButton("Continue",(dialog,i)->run.run()).show();
    }
    void pick(String op,String name){
        pending=op;
        Intent intent=new Intent(name==null?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE).setType(name==null?"*/*":"application/zip");
        if(name!=null)intent.putExtra(Intent.EXTRA_TITLE,name);
        try{startActivityForResult(intent,80);}
        catch(ActivityNotFoundException missing){Toast.makeText(this,"Open Android Files to select documents",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int request,int code,Intent data){
        super.onActivityResult(request,code,data);
        if(request==80&&code==RESULT_OK&&data!=null&&data.getData()!=null&&!pending.isEmpty()){
            String op=pending;pending="";Uri uri=data.getData();
            if(op.equals("import"))confirm("Import a test snapshot?","Both databases will be checked before the profile changes. The previous generation stays available.",()->start(op,uri));
            else start(op,uri);
        }
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);prefs=Session.prefs(this);
        if(state!=null){tab=state.getInt("tab");pending=state.getString("pending","");}
        if(!Session.busy.get()&&prefs.getBoolean("interrupted",false)){
            prefs.edit().putString("last","Previous task interrupted. Check the active profile.").putBoolean("ok",false).putBoolean("interrupted",false).apply();
        }
        if(!Session.busy.get()&&new File(getNoBackupFilesDir(),"test-profile/current").isFile())Session.request(this,"refresh",null);
        render(false);
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);b.putString("pending",pending);}
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(epoch!=Session.change||(panel==null&&showProbe()))render(true);
            if(Session.busy.get())status.setText(Session.progress);
            main.postDelayed(this,200);
        }
    };
    @Override protected void onResume(){super.onResume();main.post(tick);}
    @Override protected void onPause(){main.removeCallbacks(tick);super.onPause();}
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e){return (panel!=null&&panel.stick(e))||super.dispatchGenericMotionEvent(e);}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(panel!=null&&panel.key(e))return true;
        if(e.getAction()==KeyEvent.ACTION_DOWN){
            if(e.getKeyCode()==KeyEvent.KEYCODE_BUTTON_L1){navigate((tab+3)%4);return true;}
            if(e.getKeyCode()==KeyEvent.KEYCODE_BUTTON_R1){navigate((tab+1)%4);return true;}
            if(e.getKeyCode()==KeyEvent.KEYCODE_BUTTON_B&&tab>0){navigate(0);return true;}
        }
        return super.dispatchKeyEvent(e);
    }
    boolean showProbe(){return "probe-windows".equals(Session.action)&&Session.busy.get()&&Session.frames;}
    void render(boolean retain){
        int y=retain&&scroll!=null?scroll.getScrollY():0;
        panel=null;epoch=Session.change;
        // Keep the picture on during a test. Installs only need the processor, and the service sees to that.
        if(Session.busy.get()&&Session.action.startsWith("probe"))getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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
        TextView version=text(nav,"Foundation  "+BuildConfig.VERSION_NAME,11,DIM,false);pad(version,4,2);
        LinearLayout body=layout(false);pad(body,compact?14:25,compact?9:17);
        base.addView(body,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout top=row(body);
        TextView h=text(top,TABS[tab],compact?21:25,WHITE,true);h.setTypeface(Typeface.SERIF);
        flex(top,new Space(this));TextView badge=text(top,"LOCAL  /  PREVIEW",10,SEA,true);
        badge.setLetterSpacing(.09f);gap(body,compact?8:13);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(true);
        page=layout(false);scroll.addView(page,-1,-2);flex(body,scroll);
        if(showProbe())probePage();else switch(tab){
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
        if(busy&&Session.cancellable())button(bottom,"Cancel",false,()->Session.stop(this));
        setContentView(base);
        if(focus>=0&&nav.getChildCount()>2+focus*2){nav.getChildAt(2+focus*2).requestFocus();focus=-1;}
        if(y>0&&!showProbe())scroll.post(()->scroll.scrollTo(0,y));
    }
    String readiness(RuntimePack r){
        if(!r.installed(this))return "Setup required";
        return r.hash.equals(prefs.getString(r.id+"Passed",""))?"Test passed":"Ready to test";
    }
    void play(){
        FrameLayout hero=new FrameLayout(this);
        hero.setBackground(box(CARD,0,14));hero.setClipToOutline(true);
        hero.addView(new Vista(this),-1,dp(compact?209:240));
        LinearLayout content=layout(false);pad(content,compact?15:21,compact?14:22);
        TextView eyebrow=text(content,"THOR   /   FOUNDATION",10,GOLD,true);eyebrow.setLetterSpacing(.12f);
        gap(content,7);text(content,"Offline launcher",compact?22:30,WHITE,false).setTypeface(Typeface.SERIF);
        gap(content,5);text(content,"Test both runtimes and save recovery.\nGameplay is unavailable in this build.",compact?12:14,DIM,false);
        gap(content,compact?11:17);button(row(content),"Open setup",true,()->navigate(1));
        hero.addView(content,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));page.addView(hero,-1,-2);
        gap(page,10);LinearLayout cards=row(page);
        for(RuntimePack r:new RuntimePack[]{RuntimePack.SERVER,RuntimePack.WINDOWS}){
            LinearLayout col=layout(false);pad(col,13,10);col.setBackground(box(CARD,EDGE,9));
            text(col,r==RuntimePack.SERVER?"Local server":"Windows runtime",13,WHITE,true);
            gap(col,4);text(col,readiness(r),12,r.installed(this)?SEA:DIM,false);
            flex(cards,col);if(r==RuntimePack.SERVER)gap(cards,9);
        }
    }
    void pack(RuntimePack r,String title,String description){
        LinearLayout c=card(title+"   ·   "+readiness(r),description);
        LinearLayout buttons=row(c);
        if(r.installed(this)){
            job(buttons,"Run test",true,()->start("probe-"+r.id,null));gap(buttons,8);
        }
        job(buttons,r.installed(this)?"Reinstall":"Download",!r.installed(this),()->
            confirm("Install "+title+"?",String.format(Locale.US,"Download %.0f MB from GitHub. Allow %.1f GB of free internal storage for staging. The saved profile stays separate.",r.bytes/1000000d,(r.bytes+r.expanded+(512L<<20))/1e9),()->start("install-"+r.id,null)));
        gap(buttons,8);job(buttons,"Import ZIP",false,()->pick("install-"+r.id,null));
    }
    void setup(){
        pack(RuntimePack.SERVER,"Local server","Starts the login, patch and game servers twice, measures them and checks that they save when stopped. No game files are needed. Allow a few minutes and 0.5 GB free.");
        pack(RuntimePack.WINDOWS,"Windows runtime","First run prepares Wine offline. Allow 2.5 GB free. Move the left stick and press A when the bar appears.");
        boolean fast=prefs.getBoolean("fast",true);
        LinearLayout mode=card("Runtime speed","Fast mode uses far less CPU time. Every test checks it first and falls back by itself. Choose Compatibility only if a test still fails.");
        job(row(mode),fast?"Fast  ·  Change":"Compatibility  ·  Change",false,()->{prefs.edit().putBoolean("fast",!fast).apply();render(true);});
        boolean hw=prefs.getBoolean("hardware",true);
        LinearLayout c=card("Frame display","Compare Android hardware buffers with a CPU bitmap. Both modes copy a 320 × 180 test frame.");
        job(row(c),hw?"Hardware buffer  ·  Change":"CPU bitmap  ·  Change",false,()->{prefs.edit().putBoolean("hardware",!hw).apply();render(true);});
    }
    void backups(){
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
        LinearLayout card=card("Support report","Includes device and build details, timings, test results and the raw logs of the last six runs. The logs name folders on this device. Read them before you post them publicly. Saved databases stay out.");
        job(row(card),"Export diagnostics",true,()->pick("report","Exile4Android-diagnostics-"+System.currentTimeMillis()+".zip"));
        text(page,"Local server",14,GOLD,true);gap(page,5);text(page,prefs.getString("serverResult",prefs.getString("serverStage","Not tested yet.")),12,DIM,false);
        gap(page,12);text(page,"Frame display",14,GOLD,true);gap(page,5);text(page,prefs.getString("display","No frames measured yet."),12,DIM,false);
        if(prefs.contains("wineStage"))text(page,"Wine · "+prefs.getString("wineStage","untested"),12,DIM,false);
        if(prefs.contains("adapter"))text(page,"DXVK adapter · "+prefs.getString("adapter","unreported"),12,DIM,false);
        gap(page,12);text(page,"Recent tasks",14,GOLD,true);gap(page,6);
        text(page,prefs.getString("history","Run a test or create a backup to see timings."),12,DIM,false).setTypeface(Typeface.MONOSPACE);
    }
    void probePage(){
        text(page,"Move the left stick and press A. Listen for the short click.",13,DIM,false);
        gap(page,10);panel=new FramePanel(this);page.addView(panel,-1,dp(compact?160:232));
    }
}
