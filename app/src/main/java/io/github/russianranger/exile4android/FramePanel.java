package io.github.russianranger.exile4android;

import android.content.Context;
import android.graphics.*;
import android.hardware.HardwareBuffer;
import android.media.*;
import android.os.*;
import android.view.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.util.Locale;

/** Only the foundation probe produces this shared frame format. */
final class FramePanel extends View {
    private static native HardwareBuffer upload(ByteBuffer pixels);
    private final File directory;
    private final ByteBuffer pixels=ByteBuffer.allocateDirect(320*180*4).order(ByteOrder.LITTLE_ENDIAN);
    private final Bitmap cpu=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888);
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
    private final Rect rect=new Rect();
    private final boolean requested;
    private boolean hardware,audio,pad;
    private MappedByteBuffer buffer;
    private Bitmap bitmap;
    private int packet,buttons,lx,ly,rx,ry,lt,rt,drawn,seq,sourceFrames;
    private long first;
    private AudioTrack track;
    private String label="Waiting for D3D11";
    private final float density;
    FramePanel(Context c){
        super(c);density=c.getResources().getDisplayMetrics().density;
        directory=RuntimePack.WINDOWS.work(c);requested=Session.prefs(c).getBoolean("hardware",true);
        try{if(requested){System.loadLibrary("frames");hardware=true;}}catch(UnsatisfiedLinkError ignored){}
    }
    private void connect()throws Exception {
        File screen=new File(directory,"screen.bin");
        if(buffer==null&&screen.length()==230432){
            try(RandomAccessFile f=new RandomAccessFile(screen,"r")){
                buffer=f.getChannel().map(FileChannel.MapMode.READ_ONLY,0,230432);
                buffer.order(ByteOrder.LITTLE_ENDIAN);
            }
        }
    }
    private void sound(){
        File f=new File(directory,"click.raw");
        if(audio||f.length()!=3840)return;
        try{
            byte[] click=Files.readAllBytes(f.toPath());
            track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(24000).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(click.length).setTransferMode(AudioTrack.MODE_STATIC).build();
            if(track.write(click,0,click.length)!=click.length)throw new IOException();
            track.play();audio=true;
        } catch(Exception ignored){if(track!=null){track.release();track=null;}}
    }
    private void frame()throws Exception{
        connect();
        if(buffer==null)return;
        int before=buffer.getInt(0);
        if(before==0||(before&1)!=0||before==seq)return;
        int n=buffer.getInt(4);boolean input=buffer.getInt(8)!=0;
        pixels.clear();buffer.position(32);pixels.put(buffer);pixels.flip();
        if(buffer.getInt(0)!=before)return;
        if(hardware){
            try(HardwareBuffer b=upload(pixels)){
                bitmap=b==null?null:Bitmap.wrapHardwareBuffer(b,ColorSpace.get(ColorSpace.Named.SRGB));
                if(bitmap==null)hardware=false;
            }catch(RuntimeException|LinkageError failure){hardware=false;}
        }
        if(!hardware){
            // BGRA bytes arrive from DXGI. A mutable Android bitmap stores little-endian RGBA.
            for(int i=0;i<pixels.capacity();i+=4){
                byte red=pixels.get(i+2);pixels.put(i+2,pixels.get(i));pixels.put(i,red);
            }
            pixels.rewind();cpu.copyPixelsFromBuffer(pixels);bitmap=cpu;
        }
        seq=before;pad=input;sourceFrames=n;drawn++;
        if(first==0)first=SystemClock.elapsedRealtime();
        sound();
        if(drawn%8==1)label=metrics();
    }
    private String metrics(){
        return String.format(Locale.US,"%s   ·   %d of %d frames   ·   %.1f draws/s   ·   Pad %s   ·   Audio %s",
            hardware?"AHB":requested?"CPU fallback":"CPU",drawn,sourceFrames,
            (drawn-1)*1000.0/Math.max(1,SystemClock.elapsedRealtime()-first),pad?"received":"pending",audio?"sent":"pending");
    }
    @Override protected void onDraw(Canvas c){
        c.drawColor(0xff0b1016);
        try{frame();}catch(Exception e){label="Waiting for frame data";}
        if(bitmap!=null){
            int w=Math.min(getWidth(),(int)((getHeight()-32*density)*16/9f));
            int h=w*9/16, x=(getWidth()-w)/2;
            rect.set(x,0,x+w,h);c.drawBitmap(bitmap,null,rect,paint);
        }
        paint.setTextSize(12*density);paint.setColor(0xffffcf8b);
        c.drawText(label,12*density,getHeight()-9*density,paint);
        if(Session.busy.get())postInvalidateOnAnimation();
    }
    @Override protected void onDetachedFromWindow(){
        if(track!=null){track.release();track=null;}
        if(drawn>0)Session.prefs(getContext()).edit().putString("display",metrics()).apply();
        super.onDetachedFromWindow();
    }
    private void send(){
        if(!directory.isDirectory())return;
        ByteBuffer p=ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
        p.putInt(++packet).putShort((short)buttons).put((byte)lt).put((byte)rt)
            .putShort((short)lx).putShort((short)ly).putShort((short)rx).putShort((short)ry);
        try(FileOutputStream out=new FileOutputStream(new File(directory,"pad.bin"))){out.write(p.array());}
        catch(IOException ignored){}
    }
    boolean key(KeyEvent e){
        if(!e.isFromSource(InputDevice.SOURCE_GAMEPAD)&&!e.isFromSource(InputDevice.SOURCE_DPAD))return false;
        int mask=switch(e.getKeyCode()){
            case KeyEvent.KEYCODE_BUTTON_A -> 4096;
            case KeyEvent.KEYCODE_BUTTON_B -> 8192;
            case KeyEvent.KEYCODE_BUTTON_X -> 16384;
            case KeyEvent.KEYCODE_BUTTON_Y -> 32768;
            case KeyEvent.KEYCODE_BUTTON_START -> 16;
            case KeyEvent.KEYCODE_BUTTON_SELECT -> 32;
            case KeyEvent.KEYCODE_BUTTON_L1 -> 256;
            case KeyEvent.KEYCODE_BUTTON_R1 -> 512;
            case KeyEvent.KEYCODE_BUTTON_THUMBL -> 64;
            case KeyEvent.KEYCODE_BUTTON_THUMBR -> 128;
            case KeyEvent.KEYCODE_DPAD_UP -> 1;
            case KeyEvent.KEYCODE_DPAD_DOWN -> 2;
            case KeyEvent.KEYCODE_DPAD_LEFT -> 4;
            case KeyEvent.KEYCODE_DPAD_RIGHT -> 8;
            default -> 0;
        };
        if(mask==0)return false;
        if(e.getAction()==KeyEvent.ACTION_DOWN)buttons|=mask;else buttons&=~mask;
        send();return true;
    }
    int axis(MotionEvent e,int which){
        float n=e.getAxisValue(which);return Math.abs(n)<0.14f?0:Math.round(n*32767);
    }
    boolean stick(MotionEvent e){
        if(!e.isFromSource(InputDevice.SOURCE_JOYSTICK))return false;
        lx=axis(e,MotionEvent.AXIS_X);ly=-axis(e,MotionEvent.AXIS_Y);
        rx=axis(e,MotionEvent.AXIS_Z);ry=-axis(e,MotionEvent.AXIS_RZ);
        lt=Math.round(255*e.getAxisValue(MotionEvent.AXIS_LTRIGGER));rt=Math.round(255*e.getAxisValue(MotionEvent.AXIS_RTRIGGER));
        send();return true;
    }
}
