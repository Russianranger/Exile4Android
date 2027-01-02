package io.github.russianranger.exile4android;

import android.os.*;
import android.view.*;
import com.winlator.cmod.xserver.*;

/**
 * What the player does with the screen, a mouse or a keyboard, as the mouse and the keyboard of a PC. One finger is the left
 * button, and it can drag. A tap with two fingers is the right button, and moving both up or down is the wheel.
 */
final class Hands {
    /** A game looks where the pointer is before it believes in a click, and it has to see the button down for a picture or two. */
    private static final int PAUSE=45,TAP=300;
    private final XServer server;
    private final Compositor screen;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final int slop;
    private float scale=1,left,top;
    private boolean down,two,moved;
    private float startX,startY,wheel;
    private long began;
    private final Runnable press=()->button(Pointer.Button.BUTTON_LEFT,true),hide;

    Hands(XServer server,Compositor screen,int slop){
        this.server=server;this.screen=screen;this.slop=slop;
        hide=()->screen.showPointer(false);
    }
    /** Where the picture of the game is on the surface. */
    void place(int width,int height){
        scale=screen.scale(width,height);
        left=(width-Windows.WIDTH*scale)/2;top=(height-Windows.HEIGHT*scale)/2;
    }
    private void point(float x,float y){server.injectPointerMove(Math.round((x-left)/scale),Math.round((y-top)/scale));show();}
    /** The pointer stays for a while after the hand has gone. */
    private void show(){screen.showPointer(true);main.removeCallbacks(hide);main.postDelayed(hide,4000);}
    private void button(Pointer.Button button,boolean pressed){
        if(button==Pointer.Button.BUTTON_LEFT)down=pressed;
        if(pressed)server.injectPointerButtonPress(button);else server.injectPointerButtonRelease(button);
    }
    private void click(Pointer.Button button){button(button,true);main.postDelayed(()->button(button,false),PAUSE);}

    boolean touch(MotionEvent event){
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                two=moved=false;began=event.getEventTime();startX=event.getX();startY=event.getY();
                point(startX,startY);
                main.postDelayed(press,PAUSE);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                // The first finger did not mean the left button.
                main.removeCallbacks(press);
                if(down)button(Pointer.Button.BUTTON_LEFT,false);
                two=true;wheel=event.getY(0);
                return true;
            case MotionEvent.ACTION_MOVE:
                if(two){
                    for(float step=event.getY(0)-wheel;Math.abs(step)>=slop*3;step=event.getY(0)-wheel){
                        moved=true;wheel+=Math.copySign(slop*3,step);
                        click(step>0?Pointer.Button.BUTTON_SCROLL_UP:Pointer.Button.BUTTON_SCROLL_DOWN);
                    }
                    return true;
                }
                if(!moved&&Math.hypot(event.getX()-startX,event.getY()-startY)<slop)return true;
                moved=true;point(event.getX(),event.getY());
                return true;
            case MotionEvent.ACTION_UP:
                main.removeCallbacks(press);
                if(two){if(!moved&&event.getEventTime()-began<TAP)click(Pointer.Button.BUTTON_RIGHT);}
                else if(down)button(Pointer.Button.BUTTON_LEFT,false);
                else click(Pointer.Button.BUTTON_LEFT);
                return true;
            case MotionEvent.ACTION_CANCEL:release();return true;
            default:return true;
        }
    }
    /** Returns whether it came from a mouse. */
    boolean mouse(MotionEvent event){
        if(!event.isFromSource(InputDevice.SOURCE_MOUSE))return false;
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_HOVER_MOVE:case MotionEvent.ACTION_MOVE:case MotionEvent.ACTION_DOWN:case MotionEvent.ACTION_UP:point(event.getX(),event.getY());return true;
            case MotionEvent.ACTION_SCROLL:
                float turned=event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if(turned!=0)click(turned>0?Pointer.Button.BUTTON_SCROLL_UP:Pointer.Button.BUTTON_SCROLL_DOWN);
                return true;
            case MotionEvent.ACTION_BUTTON_PRESS:case MotionEvent.ACTION_BUTTON_RELEASE:
                point(event.getX(),event.getY());
                Pointer.Button button=event.getActionButton()==MotionEvent.BUTTON_SECONDARY?Pointer.Button.BUTTON_RIGHT
                    :event.getActionButton()==MotionEvent.BUTTON_TERTIARY?Pointer.Button.BUTTON_MIDDLE:Pointer.Button.BUTTON_LEFT;
                button(button,event.getActionMasked()==MotionEvent.ACTION_BUTTON_PRESS);
                return true;
            default:return true;
        }
    }
    void release(){
        main.removeCallbacks(press);
        if(down)button(Pointer.Button.BUTTON_LEFT,false);
    }

    /** A key without a letter of its own. It takes those for which the keyboard of the display has none. */
    private static final byte SPARE=(byte)200;
    /** Types what an on-screen keyboard has written. */
    void type(CharSequence text){
        text.codePoints().forEach(sign->{
            if(sign=='\n'){press(XKeycode.KEY_ENTER);return;}
            int symbol=sign<256?sign:0x1000000|sign;
            byte key=SPARE;
            boolean shift=false;
            int[] symbols=server.keyboard.keysyms;
            for(int i=0;i<symbols.length&&key==SPARE;i++)if(symbols[i]==symbol){key=(byte)(i/2+Keyboard.MIN_KEYCODE);shift=i%2==1;}
            try(XLock lock=server.lock(XServer.Lockable.WINDOW_MANAGER,XServer.Lockable.INPUT_DEVICE)){
                if(shift)server.keyboard.setKeyPress(XKeycode.KEY_SHIFT_L.id,0);
                server.keyboard.setKeyPress(key,symbol);
                server.keyboard.setKeyRelease(key);
                if(shift)server.keyboard.setKeyRelease(XKeycode.KEY_SHIFT_L.id);
            }
        });
    }
    void erase(int signs){for(int i=0;i<signs;i++)press(XKeycode.KEY_BKSP);}
    private void press(XKeycode key){server.injectKeyPress(key);server.injectKeyRelease(key);}
    boolean key(KeyEvent event){return server.keyboard.onKeyEvent(event);}
}
