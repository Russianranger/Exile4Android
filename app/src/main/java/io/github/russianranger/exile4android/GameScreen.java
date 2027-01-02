package io.github.russianranger.exile4android;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.opengl.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * The game on the screen. It has a process of its own, and the game begins and ends with that, so nothing that goes wrong in
 * here can touch the servers. The same screen shows the short test without the game.
 */
public final class GameScreen extends Activity implements SurfaceHolder.Callback {
    private static final String TEST="test",CLIENT="client",SETTINGS="settings",LIMIT="limit",CORES="cores",FAST="fast",DRIVER="driver",AGAIN="again",OTHERS="others",NUMBERS="numbers";
    /** One for this process. Android can make the screen anew while the game goes on. */
    private static GameRun run;
    private static Pad pad;
    private static Hands hands;
    private static Meter meter;
    private static Closeable answer;
    private static GameScreen screen;
    private static boolean test,ending;
    private static String trouble="";
    /** When it began, in milliseconds since the device has started. */
    private static long began;
    private final Handler main=new Handler(Looper.getMainLooper());
    private FrameLayout all;
    private Picture picture;
    /** What happens while there is no picture. It is at the bottom, because a program may ask something in the middle. */
    private TextView message;
    private TextView numbers;
    private LinearLayout menu;
    private Gauges gauges;
    private int counted;
    private long since;
    /** Where the picture was touched last, from its upper edge, or -1. */
    private float touched=-1;

    static Intent play(Context from,File client,Windows.Choice choice,boolean again,boolean numbers){
        return open(from,client,choice).putExtra(AGAIN,again).putExtra(NUMBERS,numbers);
    }
    /** @param others the other cores to measure, as {@link Cores#others} gives them */
    static Intent test(Context from,File client,Windows.Choice choice,String others){
        return open(from,client,choice).putExtra(TEST,true).putExtra(OTHERS,others);
    }
    private static Intent open(Context from,File client,Windows.Choice choice){
        return new Intent(from,GameScreen.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(CLIENT,client.getPath())
            .putExtra(SETTINGS,choice.settings).putExtra(LIMIT,choice.limit).putExtra(CORES,choice.cores).putExtra(FAST,choice.fast).putExtra(DRIVER,choice.driver);
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        screen=this;
        gauges=new Gauges(this);
        Window window=getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams look=window.getAttributes();
        look.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        look.preferredDisplayModeId=pace(getIntent().getIntExtra(LIMIT,30));
        window.setAttributes(look);
        window.setDecorFitsSystemWindows(false);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        all=new FrameLayout(this);all.setBackgroundColor(Color.BLACK);
        picture=new Picture(this);picture.getHolder().addCallback(this);
        all.addView(picture,-1,-1);
        message=text(15,Home.DIM);message.setGravity(Gravity.CENTER);message.setBackgroundColor(0x80000000);message.setPadding(dp(12),dp(8),dp(12),dp(8));
        FrameLayout.LayoutParams below=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);below.setMargins(dp(24),0,dp(24),dp(28));
        all.addView(message,below);
        numbers=text(12,Home.SEA);numbers.setBackgroundColor(0x80000000);numbers.setPadding(dp(6),dp(3),dp(6),dp(3));numbers.setVisibility(View.GONE);
        all.addView(numbers,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START));
        all.setOnApplyWindowInsetsListener((v,insets)->{lift(insets.getInsets(WindowInsets.Type.ime()).bottom);return insets;});
        setContentView(all);
        if(run==null&&!ending){
            // Android shows an old screen again whose game it has ended meanwhile. The servers know that, and so there is nothing to go on with.
            if(state!=null){finishAndRemoveTask();return;}
            begin(getIntent());
        }else{say();place();}
        main.post(tick);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        // The game is open already, and this only brought it to the front.
        if(run==null&&!ending){setIntent(intent);begin(intent);}
    }
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private TextView text(float size,int color){
        TextView text=new TextView(this);text.setTextSize(size);text.setTextColor(color);
        return text;
    }
    /** The slowest mode of this display that fits the game. Every picture that it does not have to show saves power. */
    private int pace(int limit){
        Display display=getDisplay();
        if(display==null||limit<=0)return 0;
        Display.Mode now=display.getMode(),best=null;
        for(Display.Mode mode:display.getSupportedModes()){
            float turns=mode.getRefreshRate()/limit;
            if(mode.getPhysicalWidth()!=now.getPhysicalWidth()||mode.getPhysicalHeight()!=now.getPhysicalHeight()||mode.getRefreshRate()<50||Math.abs(turns-Math.round(turns))>.05f)continue;
            if(best==null||mode.getRefreshRate()<best.getRefreshRate())best=mode;
        }
        return best==null?0:best.getModeId();
    }

    private void begin(Intent intent){
        test=intent.getBooleanExtra(TEST,false);
        trouble="";began=SystemClock.elapsedRealtime();
        File client=new File(intent.getStringExtra(CLIENT));
        Windows.Choice choice=new Windows.Choice(intent.getStringExtra(SETTINGS),intent.getIntExtra(LIMIT,30),intent.getStringExtra(CORES),intent.getBooleanExtra(FAST,false),intent.getStringExtra(DRIVER));
        boolean again=intent.getBooleanExtra(AGAIN,false);
        String others=intent.getStringExtra(OTHERS);
        Windows windows=RuntimePack.windows(this);
        run=new GameRun(windows);
        say();
        GameRun own=run;
        new Thread(()->{
            try{
                windows.prepare();
                windows.helper(getAssets()::open,GameState.PROGRAM);
                meter=new Meter(windows.box,true);
                own.screen.counts(meter);
                // Turnip is made for the chip of the Thor and its relatives.
                boolean turnip=choice.driver.isEmpty()?chip().matches(".*Adreno.* [67][0-9]{2}.*"):choice.driver.equals(Windows.TURNIP);
                if(test){
                    Files.deleteIfExists(new File(windows.box,Check.RESULT).toPath());
                    Files.write(new File(windows.box,Check.CORES).toPath(),others.getBytes(StandardCharsets.US_ASCII));
                    Files.write(new File(windows.box,Check.DRIVER).toPath(),(turnip?Windows.TURNIP:Windows.OWN).getBytes(StandardCharsets.US_ASCII));
                    answer=new Check.Answer(windows.box);
                }else{
                    windows.settle(getAssets()::open,choice,again);
                    GameState.forget(windows.box);
                }
                String folder=windows.game(client),helper=Windows.BOX+"\\"+GameState.PROGRAM;
                pad=new Pad(this,windows.pad);
                Map<String,String> around=windows.environment(choice,client,turnip);
                own.start(around,test?windows.command(choice.cores,helper,"check"):windows.command(choice.cores,helper,"play",folder),choice.limit,exit->main.post(()->left(exit)));
                main.post(()->{
                    hands=new Hands(own.server,own.screen,ViewConfiguration.get(this).getScaledTouchSlop());
                    place();
                });
            }catch(Exception e){
                android.util.Log.e("Exile4Android","The game does not start",e);
                main.post(()->fail(e instanceof Stop?e.getMessage():"The game could not be started. Free some storage, then try again. ("+e.getClass().getSimpleName()+")"));
            }
        },"start").start();
    }
    /** The name of the graphics chip, as its own driver gives it. */
    private static String chip(){
        EGLDisplay display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] number=new int[2];
        if(!EGL14.eglInitialize(display,number,0,number,1))return "";
        EGLConfig[] kind=new EGLConfig[1];
        EGL14.eglChooseConfig(display,new int[]{EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_NONE},0,kind,0,1,number,0);
        EGLContext context=EGL14.eglCreateContext(display,kind[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
        EGLSurface surface=EGL14.eglCreatePbufferSurface(display,kind[0],new int[]{EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE},0);
        EGL14.eglMakeCurrent(display,surface,surface,context);
        String name=GLES20.glGetString(GLES20.GL_RENDERER);
        EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
        EGL14.eglDestroySurface(display,surface);EGL14.eglDestroyContext(display,context);
        return name==null?"":name;
    }

    /** There are no servers any more. Called from {@link GameLink}, on the main thread, like the next one. */
    static void leave(){
        // Without a game nobody needs this process.
        if(run==null)android.os.Process.killProcess(android.os.Process.myPid());
        else if(!test)ended(-1);
    }
    static void freeze(boolean frozen){
        if(run==null||meter==null||run.over()||meter.frozen()==frozen)return;
        if(frozen&&pad!=null)pad.release();
        meter.freeze(frozen);
        GameRun own=run;
        new Thread(()->own.freeze(frozen),"freeze").start();
    }
    /** Nothing of Windows is left. Normally its last program has closed, and with that everything else. */
    private static void left(int exit){
        if(ending)return;
        android.util.Log.i("Exile4Android","Windows has ended with "+exit);
        File box=run.box();
        if(test?Check.read(box,null)==null:GameState.lost(box)){
            if(test&&screen!=null){screen.fail("Windows did not start. Install the Windows runtime again, under Setup. If that does not help, export the diagnostics.");return;}
        }
        ended(exit);
    }
    /** Ends whatever is still there, and then this process. */
    private static void ended(int exit){
        if(ending)return;
        ending=true;
        GameRun own=run;
        new Thread(()->{
            if(own!=null)own.end();
            if(pad!=null)pad.close();
            if(answer!=null)try{answer.close();}catch(IOException gone){/* It was closed already. */}
            Handler main=new Handler(Looper.getMainLooper());
            main.post(()->{
                if(screen!=null)screen.finishAndRemoveTask();
                // The next game gets a new process. Everything that this one has left ends with it.
                main.postDelayed(()->android.os.Process.killProcess(android.os.Process.myPid()),300);
            });
        },"end").start();
    }
    private void fail(String why){trouble=why;say();}
    private void say(){
        boolean shown=!trouble.isEmpty()||meter==null||meter.pictures()==0;
        message.setVisibility(shown?View.VISIBLE:View.GONE);
        if(!shown)return;
        long passed=(SystemClock.elapsedRealtime()-began)/1000;
        message.setText(!trouble.isEmpty()?trouble+"\nPress Back.":test?"The test begins":!GameState.read(run.box()).runs()?"Windows starts"
            :passed<120?"The game starts":"Still no picture. If it stays like this, press Back, then Save and stop, and try the other renderer on the Play page.");
    }
    /** Press Back once for the menu, and the game goes on behind it. */
    @Override public void onBackPressed(){
        if(!trouble.isEmpty()){ended(-1);return;}
        if(menu!=null)close();else menu();
    }
    private void menu(){
        if(pad!=null)pad.release();
        if(hands!=null)hands.release();
        menu=new LinearLayout(this);menu.setOrientation(LinearLayout.VERTICAL);menu.setPadding(dp(18),dp(16),dp(18),dp(16));
        GradientDrawable back=new GradientDrawable();back.setColor(0xf015202a);back.setCornerRadius(dp(12));back.setStroke(dp(1),Home.EDGE);menu.setBackground(back);
        item(test?"Go on with the test":"Back to the game",this::close);
        item("Keyboard",()->{close();keyboard();});
        boolean shown=numbers.getVisibility()==View.VISIBLE;
        item(shown?"Hide the numbers":"Show the numbers",()->{close();numbers(!shown);});
        item(test?"Stop the test":"Save and stop",()->{close();if(test)ended(-1);else Session.stopAnyway(this);});
        all.addView(menu,new FrameLayout.LayoutParams(dp(260),-2,Gravity.CENTER));
        // The stick would not find its way from the large picture to the small menu.
        picture.setFocusable(false);
        menu.getChildAt(0).requestFocus();
    }
    private void item(String name,Runnable does){
        TextView item=text(15,Home.WHITE);item.setText(name);item.setPadding(dp(14),dp(12),dp(14),dp(12));item.setFocusable(true);item.setFocusableInTouchMode(false);
        item.setOnClickListener(v->does.run());
        View.OnFocusChangeListener style=(v,focused)->{
            GradientDrawable box=new GradientDrawable();box.setCornerRadius(dp(8));box.setColor(focused?Home.GOLD:0);
            item.setBackground(box);item.setTextColor(focused?Home.BG:Home.WHITE);
        };
        item.setOnFocusChangeListener(style);style.onFocusChange(item,false);
        menu.addView(item,new LinearLayout.LayoutParams(-1,-2));
    }
    private void close(){
        all.removeView(menu);menu=null;
        picture.setFocusable(true);picture.setFocusableInTouchMode(true);picture.requestFocus();
    }
    private void keyboard(){
        picture.requestFocus();
        getSystemService(InputMethodManager.class).showSoftInput(picture,0);
    }
    /** A keyboard covers half of the screen. The picture moves up, so that the field that was touched stays in sight. Without one the lower part counts, where the chat is. */
    private void lift(int covered){
        float height=picture.getHeight(),middle=(touched<0?height:touched)-(height-covered)/2;
        picture.setTranslationY(-Math.max(0,Math.min(covered,middle)));
    }
    private void numbers(boolean shown){
        numbers.setVisibility(shown?View.VISIBLE:View.GONE);
        counted=-1;
    }

    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(meter!=null&&!ending){
                int pictures=meter.pictures();
                long now=SystemClock.elapsedRealtime();
                if(message.getVisibility()==View.VISIBLE){
                    say();
                    if(pictures>0&&trouble.isEmpty()&&getIntent().getBooleanExtra(NUMBERS,false))numbers(true);
                }
                if(numbers.getVisibility()==View.VISIBLE){
                    Vitals vitals=new Vitals();vitals.add(gauges.read());
                    numbers.setText((counted<0?"":String.format(Locale.US,"%.0f FPS",(pictures-counted)*1000f/Math.max(1,now-since)))+(vitals.live().isEmpty()?"":" · "+vitals.live()));
                    counted=pictures;since=now;
                }
            }
            main.postDelayed(this,2000);
        }
    };

    @Override protected void onStart(){super.onStart();freeze(false);}
    /** Something else covers the whole game, or the lid is closed. */
    @Override protected void onStop(){
        if(!isFinishing()&&!test)freeze(true);
        super.onStop();
    }
    @Override protected void onDestroy(){
        main.removeCallbacks(tick);
        if(screen==this)screen=null;
        // Somebody has swiped it away. It should not go on where nobody can see it.
        if(isFinishing()&&!ending&&run!=null){if(test)ended(-1);else Session.stopAnyway(this);}
        super.onDestroy();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused)return;
        WindowInsetsController bars=getWindow().getInsetsController();
        if(bars!=null){
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsets.Type.systemBars());
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder){}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){place();}
    @Override public void surfaceDestroyed(SurfaceHolder holder){if(run!=null)run.screen.show(null,0,0);}
    private void place(){
        if(run==null||!picture.getHolder().getSurface().isValid()||picture.getWidth()==0)return;
        run.screen.show(picture.getHolder().getSurface(),picture.getWidth(),picture.getHeight());
        if(hands!=null)hands.place(picture.getWidth(),picture.getHeight());
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event){
        int key=event.getKeyCode();
        if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN||key==KeyEvent.KEYCODE_VOLUME_MUTE||menu!=null||pad==null||hands==null){
            // In the menu the lower button means yes, as everywhere.
            if(menu!=null&&key==KeyEvent.KEYCODE_BUTTON_B){if(event.getAction()==KeyEvent.ACTION_UP)close();return true;}
            return super.dispatchKeyEvent(event);
        }
        if(Pad.from(event)&&pad.key(event))return true;
        return hands.key(event)||super.dispatchKeyEvent(event);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event){
        if(menu!=null||pad==null||hands==null)return super.dispatchGenericMotionEvent(event);
        return hands.mouse(event)||pad.move(event)||super.dispatchGenericMotionEvent(event);
    }

    /** Where the game appears, and what an on-screen keyboard writes into. */
    private final class Picture extends SurfaceView {
        Picture(Context context){
            super(context);setFocusable(true);setFocusableInTouchMode(true);
            // Android would lay a bright veil over it as soon as a button is pressed.
            setDefaultFocusHighlightEnabled(false);
        }
        @Override public boolean onTouchEvent(MotionEvent event){
            if(menu!=null){if(event.getActionMasked()==MotionEvent.ACTION_DOWN)close();return true;}
            if(hands==null)return true;
            touched=event.getY();
            return event.isFromSource(InputDevice.SOURCE_MOUSE)?hands.mouse(event):hands.touch(event);
        }
        @Override public boolean onCheckIsTextEditor(){return true;}
        @Override public InputConnection onCreateInputConnection(EditorInfo about){
            // Letters as they are typed: a game cannot take back a word that the keyboard would like to correct.
            about.inputType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            about.imeOptions=EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_FULLSCREEN|EditorInfo.IME_ACTION_DONE;
            return new BaseInputConnection(this,false){
                private String open="";
                private boolean write(CharSequence text,boolean done){
                    if(hands==null)return true;
                    String next=text.toString();
                    int same=0;
                    while(same<open.length()&&same<next.length()&&open.charAt(same)==next.charAt(same))same++;
                    hands.erase(open.length()-same);hands.type(next.substring(same));
                    open=done?"":next;
                    return true;
                }
                @Override public boolean commitText(CharSequence text,int cursor){return write(text,true);}
                @Override public boolean setComposingText(CharSequence text,int cursor){return write(text,false);}
                @Override public boolean finishComposingText(){open="";return true;}
                @Override public boolean deleteSurroundingText(int before,int after){if(hands!=null)hands.erase(before);return true;}
                @Override public boolean performEditorAction(int action){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(),0);return true;}
            };
        }
    }
}
