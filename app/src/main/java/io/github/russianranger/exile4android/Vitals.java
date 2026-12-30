package io.github.russianranger.exile4android;

import java.util.*;

/**
 * Power and heat during a game session. Android gives every app the battery's current, voltage and temperature, its own
 * verdict on the device's heat, and the clocks of the processor. Any of them can be missing.
 */
final class Vitals {
    /** What Android calls these steps, from PowerManager. The last three of its scale end in a shutdown. */
    private static final String[] HEAT={"cool","slightly warm","warm, some throttling","hot, strong throttling","critical","critical","critical"};
    /** Degrees of the battery, which is what suffers. Devices stop charging at 45, and it must never reach 60. */
    static final int WARN=43,STOP=47;
    /** Degrees of the processor. From about 95 on it slows itself down, and it switches itself off long before it breaks. */
    static final int SLOW=95,CRITICAL_CORE=105;
    private static final int SEVERE=3,CRITICAL=4;

    static final class Reading {
        /** Milliseconds, any origin. The second kind stands still while the device sleeps. */
        long at,awake;
        /** The screen is off: the lid is closed, or the player has put the device to sleep. */
        boolean dark;
        /** Microamperes in either direction, or 0 if unknown. Some devices give milliamperes. */
        long current;
        int millivolts,level=-1;
        /** Of the battery, in tenths of a degree, or 0 if unknown. */
        int temperature;
        /** Of the processor, in degrees, or 0 if unknown. */
        int processor;
        boolean charging;
        /** Android's scale from 0 to 6, or -1. */
        int heat=-1;
        /** Megahertz of each kind of core, from the smallest to the largest. */
        int[] clocks={};
        /** Watts taken from the battery, or 0 if there is no telling. */
        double watts(){
            double ampere=Math.abs(current)/(Math.abs(current)<20000?1e3:1e6);
            return charging?0:ampere*millivolts/1000;
        }
    }
    private final Deque<Reading> recent=new ArrayDeque<>();
    private Reading first,last;
    private double energy,seconds;
    private int hottest,core,heat=-1,tooHot,warm;
    /** Milliseconds with the screen off, and how many of them the device has slept. */
    private long dark,slept;
    private boolean plugged;
    private double[] clocks={};
    private long readings;

    void add(Reading now){
        // What was drawn since the last look. A device that slept in between has drawn next to nothing.
        double passed=last==null?0:(now.at-last.at)/1000d;
        if(passed>0&&passed<60&&now.watts()>0&&!now.dark){energy+=now.watts()*passed;seconds+=passed;}
        if(last!=null&&last.dark){
            dark+=now.at-last.at;slept+=Math.max(0,now.at-last.at-(now.awake-last.awake));
            plugged|=last.charging||now.charging;
        }
        if(first==null)first=now;
        last=now;readings++;
        hottest=Math.max(hottest,now.temperature);core=Math.max(core,now.processor);heat=Math.max(heat,now.heat);
        if(clocks.length!=now.clocks.length)clocks=new double[now.clocks.length];
        for(int i=0;i<clocks.length;i++)clocks[i]+=(now.clocks[i]-clocks[i])/readings;
        // One odd value is no reason to end a game.
        tooHot=critical(now)?tooHot+1:0;
        warm=warm(now)?warm+1:0;
        recent.add(now);
        while(now.at-recent.peek().at>30000)recent.remove();
    }
    /** Whether this one reading is a reason for a break. */
    static boolean warm(Reading now){return now.temperature>=WARN*10||now.heat>=SEVERE||now.processor>=SLOW;}
    /** Whether this one reading is beyond the limits. */
    static boolean critical(Reading now){return now.temperature>=STOP*10||now.heat>=CRITICAL||now.processor>=CRITICAL_CORE;}
    /** What is too hot, for the player. */
    static String cause(Reading now){
        return now.processor>=CRITICAL_CORE?"processor "+now.processor+" °C":now.temperature>=STOP*10?"battery "+degrees(now.temperature):"heat state "+HEAT[Math.max(0,Math.min(now.heat,6))];
    }
    /** The same for a break, which begins earlier. */
    static String warmth(Reading now){
        return now.temperature>(WARN-3)*10?"battery "+degrees(now.temperature):now.processor>=SLOW-15?"processor "+now.processor+" °C":"heat state "+HEAT[Math.max(0,Math.min(now.heat,6))];
    }
    /** The device or its battery is so hot that the session should end now. */
    boolean tooHot(){return tooHot>=3;}
    /** Time for a break. */
    boolean warm(){return warm>=3;}
    /** The break was long enough. */
    boolean cooled(){return last==null||last.temperature<=(WARN-3)*10&&last.processor<SLOW-15&&last.heat<SEVERE;}

    /** Minutes with the screen off. */
    long dark(){return (dark+30000)/60000;}
    /** How many of these the device has really slept, or -1 if it was on a charger, because then none does. */
    long asleep(){return plugged?-1:(slept+30000)/60000;}

    /** For the screen during a session: the last half minute. */
    String live(){
        if(last==null)return "";
        double watts=0;
        int counted=0;
        for(Reading one:recent)if(one.watts()>0){watts+=one.watts();counted++;}
        List<String> parts=new ArrayList<>();
        if(last.charging)parts.add("charging");
        else if(counted>0)parts.add(String.format(Locale.US,"%.1f W",watts/counted));
        if(last.processor>0)parts.add("processor "+last.processor+" °C");
        if(last.temperature>0)parts.add("battery "+degrees(last.temperature));
        if(last.heat>0)parts.add(HEAT[Math.min(last.heat,6)]);
        return String.join(" · ",parts);
    }
    /** For the report and the list of sessions, or empty. */
    String summary(){
        if(first==null)return "";
        List<String> parts=new ArrayList<>();
        if(seconds>=30)parts.add(String.format(Locale.US,"%.1f W",watts()));
        if(core>0)parts.add("processor at most "+core+" °C");
        if(first.temperature>0)parts.add("battery "+first.temperature/10+" to "+degrees(hottest));
        if(heat>0)parts.add("at most "+HEAT[Math.min(heat,6)]);
        if(clocks.length>0&&clocks[clocks.length-1]>0){
            StringBuilder text=new StringBuilder("cores at ");
            for(int i=0;i<clocks.length;i++)text.append(i==0?"":" / ").append(String.format(Locale.US,"%.1f",clocks[i]/1000));
            parts.add(text+" GHz");
        }
        return String.join(" · ",parts);
    }
    /** The average while the battery was in use, or 0. */
    double watts(){return seconds>0?energy/seconds:0;}
    int hottest(){return hottest;}
    /** The highest temperature of the processor, or 0. */
    int core(){return core;}
    int heat(){return heat;}
    Reading first(){return first;}
    Reading last(){return last;}
    static String degrees(int tenths){return String.format(Locale.US,"%.0f °C",tenths/10d);}
}
