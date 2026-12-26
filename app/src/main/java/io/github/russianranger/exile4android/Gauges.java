package io.github.russianranger.exile4android;

import android.content.*;
import android.os.*;
import java.io.File;
import java.util.*;

/** Reads what Android tells every app about power, heat and clocks. Cheap enough for every few seconds. */
final class Gauges {
    private final Context context;
    private final BatteryManager battery;
    private final PowerManager power;
    private final List<File> clocks=new ArrayList<>();
    final Thermometer thermometer=new Thermometer();
    Gauges(Context context){
        this.context=context;
        battery=context.getSystemService(BatteryManager.class);
        power=context.getSystemService(PowerManager.class);
        for(Cores.Group group:Cores.groups())clocks.add(new File(group.folder,"scaling_cur_freq"));
    }
    Vitals.Reading read(){
        Vitals.Reading now=new Vitals.Reading();
        now.at=SystemClock.elapsedRealtime();now.awake=SystemClock.uptimeMillis();
        now.dark=!power.isInteractive();
        // The last state that Android has sent around. Nothing is registered by this.
        Intent state=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(state!=null){
            now.millivolts=state.getIntExtra(BatteryManager.EXTRA_VOLTAGE,0);
            now.temperature=state.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0);
            now.level=state.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
            now.charging=state.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
        }
        long current=battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        if(current!=Long.MIN_VALUE)now.current=current;
        now.heat=power.getCurrentThermalStatus();
        now.processor=thermometer.read();
        now.clocks=new int[clocks.size()];
        for(int i=0;i<now.clocks.length;i++)now.clocks[i]=Cores.number(clocks.get(i))/1000;
        return now;
    }
}
