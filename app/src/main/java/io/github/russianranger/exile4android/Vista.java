package io.github.russianranger.exile4android;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Random;

/** Static dusk landscape, drawn once by the view display list. */
final class Vista extends View {
    final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    Vista(Context context){super(context);}
    private void shape(Canvas c,int color,float... xy){
        Path p=new Path();p.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)p.lineTo(xy[i],xy[i+1]);
        p.close();ink.setColor(color);c.drawPath(p,ink);
    }
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),s=Math.min(w/650f,h/230f);
        if(s<=0)return;
        ink.setShader(new LinearGradient(0,0,0,h,new int[]{0xff12222e,0xff46545b,0xffdb935a,0xff1c2026},new float[]{0,.42f,.69f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,ink);
        c.save();c.translate(w*.788f,h*.41f);c.scale(s,s);
        ink.setShader(new RadialGradient(0,0,135,new int[]{0xffffce83,0x99f3ad60,0x00d49965},null,Shader.TileMode.CLAMP));
        c.drawCircle(0,0,135,ink);ink.setShader(null);
        Random rng=new Random(73);
        for(int i=0;i<105;i++){
            ink.setColor(0x69fff2cc);c.drawCircle(rng.nextInt(540)-320,rng.nextInt(120)-130,rng.nextFloat()*.85f,ink);
        }
        ink.setColor(0xffffdfa9);c.drawCircle(0,0,42,ink);
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(.85f);ink.setColor(0xaffadc99);
        c.drawCircle(0,0,51,ink);c.drawCircle(0,0,69,ink);
        for(int i=0;i<48;i++){c.rotate(7.5f);c.drawLine(0,-68,0,i%6==0?-77:-70,ink);}
        ink.setStyle(Paint.Style.FILL);
        for(int layer=0;layer<4;layer++){
            int tone=new int[]{0xff79645b,0xff564b49,0xff303741,0xff131c25}[layer];
            Path ridge=new Path();ridge.moveTo(-900,350);float noise=0;
            for(int i=-900;i<600;i+=3){
                noise=noise*.88f+rng.nextFloat()*5-2.5f;
                float y=(float)(37+layer*27-14*Math.sin(i*.047+layer*1.8)-Math.min(64,Math.abs(i)*.43)+noise);
                ridge.lineTo(i,y);
                if(layer>=2&&Math.abs(i)>44&&rng.nextFloat()<.50f){
                    float height=5+rng.nextFloat()*(layer==3?45:18);
                    for(int k=0;k<4;k++){
                        float yy=y-height+k*height*.20f,b=(k+1)*.045f*height;
                        shape(c,tone,i,yy,i+b,yy+height*.40f,i-b,yy+height*.40f);
                    }
                }
            }
            ridge.lineTo(600,350);ridge.close();ink.setColor(tone);c.drawPath(ridge,ink);
        }
        shape(c,0xff141e25,-110,165,-60,96,-32,84,0,79,37,80,74,98,140,183);
        for(int sign:new int[]{-1,1}){
            c.save();c.scale(sign,1);
            shape(c,0xff24303a,13,82,16,1,21,-17,28,1,34,84);
            shape(c,0xff101a22,21,-17,28,1,34,84,21,82);
            shape(c,0xffd6a66b,13,82,16,1,21,-17,18,2,15,82);
            shape(c,0xff121c26,33,84,35,26,40,12,46,31,48,88);
            shape(c,0xffb08e66,35,26,40,12,36,29,34,81);
            c.restore();
        }
        shape(c,0xfff7d797,0,5,5,19,0,33,-5,19);
        ink.setColor(0x77ab8157);ink.setStrokeWidth(1);
        for(int i=0;i<13;i++){float y=82+i*i*.45f;c.drawLine(-9-i*2,y,9+i*2,y,ink);}
        c.restore();
        ink.setShader(new LinearGradient(0,0,w,0,new int[]{0xff101a23,0xf2101a23,0x99101a23,0x0d101a23},new float[]{0,.32f,.55f,.75f},Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,ink);ink.setShader(null);
    }
}
