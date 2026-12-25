package io.github.russianranger.exile4android;

import java.io.*;
import java.util.*;

/** The processor's own temperature, on devices that let apps read it. It answers within seconds, the battery only within minutes. */
final class Thermometer {
    private static final int SENSORS=8;
    private final List<File> sensors=new ArrayList<>();
    Thermometer(){this(new File("/sys/class/thermal"));}
    Thermometer(File home){
        File[] zones=home.listFiles(f->f.getName().matches("thermal_zone[0-9]+"));
        if(zones==null)return;
        Arrays.sort(zones,Comparator.comparing(File::getName));
        // Qualcomm has a few sensors for the whole block, and more than one for each core.
        for(String kind:new String[]{"cpuss.*","(?:cpu|mtktscpu|soc).*"}){
            for(File zone:zones)if(sensors.size()<SENSORS&&Cores.text(new File(zone,"type")).toLowerCase(Locale.ROOT).matches(kind)&&degrees(new File(zone,"temp"))>0)
                sensors.add(new File(zone,"temp"));
            if(!sensors.isEmpty())return;
        }
    }
    /** Degrees at the hottest place, or 0 if there is no telling. */
    int read(){
        int hottest=0;
        for(File sensor:sensors)hottest=Math.max(hottest,degrees(sensor));
        return hottest;
    }
    int sensors(){return sensors.size();}
    /** Most give thousandths. Sleeping sensors give nonsense. */
    private static int degrees(File sensor){
        int value=Cores.number(sensor);
        if(value>=1000)value/=1000;
        return value>=10&&value<=130?value:0;
    }
}
