package io.github.russianranger.exile4android;

import android.content.Context;
import android.net.*;
import android.os.*;
import android.view.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The controller, as the game sees it: one for an Xbox, whatever buttons the device itself or a connected controller has. It
 * speaks to native/pad.c inside Wine, with the events of Linux. The other way come the game's wishes for vibration.
 */
final class Pad {
    private static final int SYNC=0,KEY=1,AXIS=3,FORCE=21,EVENT=24;
    /** Linux' numbers for what Android calls a button. */
    private static final int[][] KEYS={{KeyEvent.KEYCODE_BUTTON_A,0x130},{KeyEvent.KEYCODE_BUTTON_B,0x131},{KeyEvent.KEYCODE_BUTTON_X,0x133},{KeyEvent.KEYCODE_BUTTON_Y,0x134},
        {KeyEvent.KEYCODE_BUTTON_L1,0x136},{KeyEvent.KEYCODE_BUTTON_R1,0x137},{KeyEvent.KEYCODE_BUTTON_SELECT,0x13a},{KeyEvent.KEYCODE_BUTTON_START,0x13b},
        {KeyEvent.KEYCODE_BUTTON_THUMBL,0x13d},{KeyEvent.KEYCODE_BUTTON_THUMBR,0x13e}};
    private static final int X=0,Y=1,RIGHT_X=3,RIGHT_Y=4,RIGHT_TRIGGER=9,LEFT_TRIGGER=10,CROSS_X=16,CROSS_Y=17,ALL=18;
    private final Context context;
    private final LocalSocket place=new LocalSocket(LocalSocket.SOCKET_SEQPACKET);
    private final LocalServerSocket door;
    private final List<LocalSocket> listeners=new CopyOnWriteArrayList<>();
    private final int[] axes=new int[ALL];
    private final Set<Integer> pressed=new TreeSet<>();
    private final ByteBuffer news=ByteBuffer.allocate(EVENT*32).order(ByteOrder.LITTLE_ENDIAN);
    /** The one that was used last. It is also the one that vibrates. */
    private volatile InputDevice device;
    private volatile int strong,weak,length;

    /** @param folder where Wine looks for controllers */
    Pad(Context context,File folder)throws IOException {
        this.context=context;
        File at=new File(folder,"event0");
        at.delete();
        place.bind(new LocalSocketAddress(at.getPath(),LocalSocketAddress.Namespace.FILESYSTEM));
        door=new LocalServerSocket(place.getFileDescriptor());
        Thread clerk=new Thread(()->{
            while(true)try{
                LocalSocket next=door.accept();
                listeners.add(next);
                Thread ear=new Thread(()->listen(next),"vibration");ear.setDaemon(true);ear.start();
            }catch(IOException closed){return;}
        },"controller");
        clerk.setDaemon(true);clerk.start();
    }
    void close(){
        try{door.close();place.close();}catch(IOException gone){/* It was closed already. */}
        for(LocalSocket listener:listeners)close(listener);
    }
    private void close(LocalSocket listener){
        listeners.remove(listener);
        try{listener.close();}catch(IOException gone){/* It was closed already. */}
    }

    /** Whether this comes from a controller, or from the buttons of a device like the Thor. */
    static boolean from(InputEvent event){
        int source=event.getSource();
        return (source&InputDevice.SOURCE_GAMEPAD)==InputDevice.SOURCE_GAMEPAD||(source&InputDevice.SOURCE_JOYSTICK)==InputDevice.SOURCE_JOYSTICK
            ||event.getDevice()!=null&&event.getDevice().supportsSource(InputDevice.SOURCE_GAMEPAD);
    }
    /** Returns whether the game gets to know of it. */
    synchronized boolean key(KeyEvent event){
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(!down&&event.getAction()!=KeyEvent.ACTION_UP)return false;
        device=event.getDevice();
        news.clear();
        switch(event.getKeyCode()){
            // Some controllers have no axes for these.
            case KeyEvent.KEYCODE_BUTTON_L2:if(!has(MotionEvent.AXIS_LTRIGGER,MotionEvent.AXIS_BRAKE))axis(LEFT_TRIGGER,down?255:0);break;
            case KeyEvent.KEYCODE_BUTTON_R2:if(!has(MotionEvent.AXIS_RTRIGGER,MotionEvent.AXIS_GAS))axis(RIGHT_TRIGGER,down?255:0);break;
            case KeyEvent.KEYCODE_DPAD_LEFT:axis(CROSS_X,down?-1:0);break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:axis(CROSS_X,down?1:0);break;
            case KeyEvent.KEYCODE_DPAD_UP:axis(CROSS_Y,down?-1:0);break;
            case KeyEvent.KEYCODE_DPAD_DOWN:axis(CROSS_Y,down?1:0);break;
            default:
                int code=0;
                for(int[] key:KEYS)if(key[0]==event.getKeyCode())code=key[1];
                if(code==0)return false;
                if(down?pressed.add(code):pressed.remove(code))put(KEY,code,down?1:0);
        }
        tell();
        return true;
    }
    synchronized boolean move(MotionEvent event){
        if((event.getSource()&InputDevice.SOURCE_JOYSTICK)!=InputDevice.SOURCE_JOYSTICK||event.getActionMasked()!=MotionEvent.ACTION_MOVE)return false;
        device=event.getDevice();
        news.clear();
        boolean z=has(MotionEvent.AXIS_Z,MotionEvent.AXIS_RZ);
        axis(X,stick(event,MotionEvent.AXIS_X));axis(Y,stick(event,MotionEvent.AXIS_Y));
        axis(RIGHT_X,stick(event,z?MotionEvent.AXIS_Z:MotionEvent.AXIS_RX));axis(RIGHT_Y,stick(event,z?MotionEvent.AXIS_RZ:MotionEvent.AXIS_RY));
        if(has(MotionEvent.AXIS_LTRIGGER,MotionEvent.AXIS_BRAKE))axis(LEFT_TRIGGER,trigger(event,MotionEvent.AXIS_LTRIGGER,MotionEvent.AXIS_BRAKE));
        if(has(MotionEvent.AXIS_RTRIGGER,MotionEvent.AXIS_GAS))axis(RIGHT_TRIGGER,trigger(event,MotionEvent.AXIS_RTRIGGER,MotionEvent.AXIS_GAS));
        if(has(MotionEvent.AXIS_HAT_X,MotionEvent.AXIS_HAT_Y)){axis(CROSS_X,Math.round(event.getAxisValue(MotionEvent.AXIS_HAT_X)));axis(CROSS_Y,Math.round(event.getAxisValue(MotionEvent.AXIS_HAT_Y)));}
        tell();
        return true;
    }
    /** Lets go of everything, for example because something else covers the game. */
    synchronized void release(){
        news.clear();
        for(int code:pressed)put(KEY,code,0);
        pressed.clear();
        for(int i=0;i<ALL;i++)axis(i,0);
        tell();
    }
    private boolean has(int one,int other){
        InputDevice from=device;
        return from!=null&&(from.getMotionRange(one)!=null||from.getMotionRange(other)!=null);
    }
    private int stick(MotionEvent event,int axis){
        float value=event.getAxisValue(axis);
        InputDevice.MotionRange range=device==null?null:device.getMotionRange(axis,event.getSource());
        // What the device itself calls the middle.
        return Math.abs(value)<=(range==null?0:range.getFlat())?0:Math.round(Math.max(-1,Math.min(1,value))*32767);
    }
    private int trigger(MotionEvent event,int one,int other){return Math.round(Math.max(0,Math.min(1,Math.max(event.getAxisValue(one),event.getAxisValue(other))))*255);}
    private void axis(int axis,int value){
        if(axes[axis]==value)return;
        axes[axis]=value;
        put(AXIS,axis,value);
    }
    private void put(int type,int code,int value){
        if(news.remaining()<2*EVENT)return;
        long now=System.currentTimeMillis();
        news.putLong(now/1000).putLong(now%1000*1000).putShort((short)type).putShort((short)code).putInt(value);
    }
    /** Every listener gets it in one piece. One that does not listen any more is dropped. */
    private void tell(){
        if(news.position()==0)return;
        put(SYNC,0,0);
        for(LocalSocket listener:listeners)try{listener.getOutputStream().write(news.array(),0,news.position());}
        catch(IOException gone){close(listener);}
    }

    private void listen(LocalSocket listener){
        byte[] word=new byte[64];
        try(InputStream in=listener.getInputStream()){
            int n;
            while((n=in.read(word))>0){
                ByteBuffer said=ByteBuffer.wrap(word,0,n).order(ByteOrder.LITTLE_ENDIAN);
                if(n==8&&said.getShort(0)==0x4645){strong=said.getShort(2)&0xffff;weak=said.getShort(4)&0xffff;length=said.getShort(6)&0xffff;}
                else if(n==EVENT&&said.getShort(16)==FORCE)vibrate(said.getInt(20)>0);
            }
        }catch(IOException gone){/* The program has ended. */}
        close(listener);
    }
    private void vibrate(boolean on){
        int power=Math.max(strong,weak)>>8;
        InputDevice own=device;
        Vibrator motor=own==null?null:own.getVibrator();
        if(motor==null||!motor.hasVibrator())motor=context.getSystemService(Vibrator.class);
        if(motor==null||!motor.hasVibrator())return;
        if(!on||power==0)motor.cancel();
        // The game says when it is over. This is for the case that it does not come to that.
        else motor.vibrate(VibrationEffect.createOneShot(Math.min(Math.max(length,20),2000),motor.hasAmplitudeControl()?power:VibrationEffect.DEFAULT_AMPLITUDE));
    }
}
