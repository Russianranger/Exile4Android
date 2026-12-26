package io.github.russianranger.exile4android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * What native/check.c found out inside Winlator, without the game: whether the graphics chip draws the right picture and how
 * fast, and what else the game would find. It says after every step how far it has come.
 */
final class WinlatorCheck {
    static final String FIRST="check.cmd",RESULT="check.txt";
    private final Map<String,String> facts=new HashMap<>();
    private WinlatorCheck(){}
    static File shortcut(File client){return new File(ClientFolder.own(client),"Check.desktop");}
    /** The last result, or null. */
    static WinlatorCheck read(File client){
        WinlatorCheck check=new WinlatorCheck();
        try{
            File file=new File(ClientFolder.own(client),RESULT);
            if(file.length()>8192)return null;
            for(String line:new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).split("\\R")){
                int at=line.indexOf('=');
                if(at>0)check.facts.put(line.substring(0,at),line.substring(at+1).trim());
            }
        }catch(IOException none){return null;}
        return check.facts.containsKey("stage")?check:null;
    }
    private String fact(String name){return facts.getOrDefault(name,"");}
    private int number(String name){return fact(name).matches("[0-9]{1,9}")?Integer.parseInt(fact(name)):0;}
    /** Pictures in a second. */
    double rate(){return number("ms")==0?0:number("frames")*1000d/number("ms");}
    private boolean chip(){return fact("vulkan").contains(", Vulkan ");}
    /** Winlator puts its own layer around the driver, and that says so in the name. */
    private static String name(String chip){return chip.replaceFirst(", Vulkan .*","").replaceFirst("^Wrapper\\((.*)\\)$","$1");}
    /** Whether there is nothing more to come. */
    boolean over(){return fact("stage").equals("done")||!fact("end").isEmpty();}
    boolean good(){return fact("stage").equals("done")&&fact("picture").equals("right")&&rate()>0;}
    /** For the player: what he can count on, or what is wrong and what to try. */
    String text(){
        String last=chip()?"Vulkan finds "+name(fact("vulkan"))+".":"Vulkan finds no graphics chip either. Look at the graphics driver of the container.";
        String other=chip()?" "+last+" Try Vulkan under Game settings on the Play page, or another DXVK version.":" "+last;
        if(!fact("stage").equals("done")){
            String step=fact("stage").equals("vulkan")?"while it looked for the graphics chip":fact("stage").equals("graphics")?"while DirectX 11 started":fact("stage").equals("picture")?"while it drew":"at its start";
            return "The test stopped "+step+(fact("end").equals("crash")?", with a crash":fact("end").equals("silence")?", without an answer":"")+"."
                +(fact("stage").matches("graphics|picture")?other:"");
        }
        if(!fact("device").equals("0"))return "DirectX 11 does not start"+(fact("device").isEmpty()?"":", error "+fact("device"))+"."+other;
        if(!good())return "DirectX 11 starts, but the picture comes out wrong."+other;
        return String.format(Locale.US,"%s draws %.0f pictures a second. ",fact("chip").isEmpty()?"The graphics chip":name(fact("chip")),rate())
            // Winlator can pretend that there is a controller. Only a button says that it works.
            +(fact("used").equals("1")?"The controller works.":fact("pad").equals("1")?"No button of the controller was pressed.":"No controller was seen.")
            +(fact("sound").equals("1")?"":" The sound did not play.")
            +(fact("layer").equals("translated")?" The graphics layer runs translated. Choose the DXVK version named above to save power.":"");
    }
    /** Everything, for the report. */
    @Override public String toString(){return new TreeMap<>(facts).toString();}
}
